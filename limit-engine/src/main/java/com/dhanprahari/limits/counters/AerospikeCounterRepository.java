package com.dhanprahari.limits.counters;

import com.aerospike.client.AerospikeException;
import com.aerospike.client.Bin;
import com.aerospike.client.IAerospikeClient;
import com.aerospike.client.Key;
import com.aerospike.client.Operation;
import com.aerospike.client.Record;
import com.aerospike.client.ResultCode;
import com.aerospike.client.policy.RecordExistsAction;
import com.aerospike.client.cdt.ListOrder;
import com.aerospike.client.cdt.ListPolicy;
import com.aerospike.client.cdt.ListReturnType;
import com.aerospike.client.cdt.ListWriteFlags;
import com.aerospike.client.cdt.MapOrder;
import com.aerospike.client.cdt.MapPolicy;
import com.aerospike.client.cdt.MapReturnType;
import com.aerospike.client.cdt.MapWriteFlags;
import com.aerospike.client.exp.Exp;
import com.aerospike.client.exp.ExpOperation;
import com.aerospike.client.exp.ExpReadFlags;
import com.aerospike.client.exp.ExpWriteFlags;
import com.aerospike.client.exp.ListExp;
import com.aerospike.client.exp.MapExp;
import com.aerospike.client.policy.WritePolicy;
import com.dhanprahari.common.Channel;
import com.dhanprahari.limits.counters.Counter.DailyAmount;
import com.dhanprahari.limits.counters.Counter.MonthlyAmount;
import com.dhanprahari.limits.counters.Counter.RecentCount;
import com.dhanprahari.limits.counters.WindowCalculator.Windows;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * Check-and-consume in exactly ONE Aerospike {@code operate()} call (one network round trip).
 *
 * <p>Record {@code limits.acct_counters[accountId]}:
 * <pre>
 *   day   map  {"yyyyMMdd" -> paise, "yyyyMMdd|UPI" -> paise, ...}   trimmed to today + yesterday
 *   month map  {"yyyyMM"   -> paise, "yyyyMM|UPI"   -> paise, ...}   trimmed to this + last month
 *   mins  ordered list of epoch minutes, one entry per allowed txn    trimmed to the last 60 minutes
 * </pre>
 *
 * <p>Why atomic: Aerospike executes all operations of one operate() on a record under that record's
 * lock, so no other transaction can interleave between the read and the increment. With 200 concurrent
 * ₹6k requests against a ₹10k limit, exactly one sees "before = 0" and wins (see ConcurrentLimitIT).
 *
 * <p>Why a scratch bin: operations inside an operate() run in sequence, so after the {@code day} write,
 * re-evaluating the limit check for the {@code month} write would see the NEW day value and fail.
 * Instead the check is evaluated ONCE on the before-state and stored in {@code _ok}; each counter write
 * is guarded by that bin ({@code cond(_ok, newValue, unknown)} with EVAL_NO_FAIL = skip the write when
 * not ok), and {@code _ok} is deleted at the end. A DENY therefore never changes a counter (it does touch
 * the record to set/remove {@code _ok}).
 *
 * <p>Why a list for velocity: expressions can count list items in a value range but cannot sum map
 * values, so "transactions in the last N minutes" is a single COUNT over the epoch-minute range.
 */
public class AerospikeCounterRepository implements CounterRepository {

    static final String DAY_BIN = "day";
    static final String MONTH_BIN = "month";
    static final String MINS_BIN = "mins";
    static final String OK_BIN = "_ok";
    private static final String ALLOWED = "allowed";

    private static final MapPolicy MAP_POLICY = new MapPolicy(MapOrder.KEY_ORDERED, MapWriteFlags.DEFAULT);
    private static final ListPolicy LIST_POLICY = new ListPolicy(ListOrder.ORDERED, ListWriteFlags.DEFAULT);

    private final IAerospikeClient client;
    private final String namespace;
    private final String set;
    private final WindowCalculator windowCalculator;
    private final WritePolicy writePolicy;

    /**
     * @param writePolicy must have {@code maxRetries = 0}: this operate() is not idempotent, and a client
     *                    retry after a timeout whose first attempt DID apply would consume the limit twice.
     */
    public AerospikeCounterRepository(IAerospikeClient client, String namespace, String set,
                                      WindowCalculator windowCalculator, WritePolicy writePolicy) {
        if (writePolicy.maxRetries != 0) {
            throw new IllegalArgumentException("Counter writes must not be retried by the client (maxRetries must be 0)");
        }
        this.client = client;
        this.namespace = namespace;
        this.set = set;
        this.windowCalculator = windowCalculator;
        this.writePolicy = writePolicy;
    }

    @Override
    public CounterResult tryConsume(String accountId, Channel channel, long amountPaise,
                                    List<CounterLimit> limits, List<Counter> observed, Instant now) {
        Windows w = windowCalculator.windowsAt(now);
        List<Counter> counters = Stream.concat(limits.stream().map(CounterLimit::counter),
                observed.stream()).distinct().toList();

        List<Operation> ops = new ArrayList<>();
        // 1. Before-values, under the same lock as the writes below.
        for (int i = 0; i < counters.size(); i++) {
            ops.add(ExpOperation.read(readBinName(i), Exp.build(currentValue(counters.get(i), w)), ExpReadFlags.DEFAULT));
        }
        // 2. Decide once, on the before-state.
        ops.add(ExpOperation.write(OK_BIN, Exp.build(allLimitsHold(limits, w)), ExpWriteFlags.DEFAULT));
        // 3. Counter writes, each skipped unless _ok is true.
        ops.add(guardedWrite(DAY_BIN, newDayMap(w, channel, amountPaise)));
        ops.add(guardedWrite(MONTH_BIN, newMonthMap(w, channel, amountPaise)));
        ops.add(guardedWrite(MINS_BIN, newMinuteList(w)));
        // 4. Report the decision and drop the scratch bin.
        ops.add(ExpOperation.read(ALLOWED, Exp.build(Exp.boolBin(OK_BIN)), ExpReadFlags.DEFAULT));
        ops.add(Operation.put(Bin.asNull(OK_BIN)));

        Record record;
        try {
            record = client.operate(writePolicy, new Key(namespace, set, accountId), ops.toArray(Operation[]::new));
        } catch (AerospikeException.Timeout | AerospikeException.Connection
                 | AerospikeException.InvalidNode | AerospikeException.Backoff e) {
            throw new CounterStoreUnavailableException("Aerospike unavailable: " + e.getMessage(), e);
        } catch (AerospikeException e) {
            if (e.getResultCode() == ResultCode.KEY_BUSY) {
                // Hot account: rejected before being applied, so nothing was consumed (fail closed, retryable).
                throw new CounterStoreBusyException("Account record busy: " + e.getMessage(), e);
            }
            if (e.getResultCode() == ResultCode.KEY_NOT_FOUND_ERROR) {
                // Only possible on a brand-new account whose first transaction is denied: the operate()
                // creates the record, removes its only bin (_ok) and nothing remains, which the server
                // reports as "not found". The record did not exist, so every before-value was 0.
                return deniedOnNewAccount(counters);
            }
            throw e;
        }

        Map<Counter, Long> before = new HashMap<>();
        for (int i = 0; i < counters.size(); i++) {
            before.put(counters.get(i), record.getLong(readBinName(i)));
        }
        return new CounterResult(record.getBoolean(ALLOWED), before);
    }

    @Override
    public void release(String accountId, Channel channel, long amountPaise, Instant decidedAt) {
        Windows w = windowCalculator.windowsAt(decidedAt);
        WritePolicy policy = new WritePolicy(writePolicy);
        policy.recordExistsAction = RecordExistsAction.UPDATE_ONLY; // never create a record just to release
        try {
            client.operate(policy, new Key(namespace, set, accountId),
                    releaseWrite(DAY_BIN, w.dayKey(), channel, amountPaise),
                    releaseWrite(MONTH_BIN, w.monthKey(), channel, amountPaise));
        } catch (AerospikeException.Timeout | AerospikeException.Connection
                 | AerospikeException.InvalidNode | AerospikeException.Backoff e) {
            throw new CounterStoreUnavailableException("Aerospike unavailable: " + e.getMessage(), e);
        } catch (AerospikeException e) {
            if (e.getResultCode() != ResultCode.KEY_NOT_FOUND_ERROR) {
                throw e;
            }
            // Record expired or never existed: nothing left to release.
        }
    }

    /**
     * Decrements the total and channel keys of one window, but ONLY keys that still exist. A plain map
     * increment would re-create an already-trimmed window with a negative value (Aerospike's UPDATE_ONLY
     * flag does not apply to increment), silently granting extra limit. Skipped entirely if the bin is absent.
     */
    private static Operation releaseWrite(String bin, String windowKey, Channel channel, long amount) {
        Exp decremented = decrementIfPresent(Windows.channelKey(windowKey, channel.name()), amount,
                decrementIfPresent(windowKey, amount, Exp.mapBin(bin)));
        return ExpOperation.write(bin, Exp.build(Exp.cond(Exp.binExists(bin), decremented, Exp.unknown())),
                ExpWriteFlags.EVAL_NO_FAIL);
    }

    private static Exp decrementIfPresent(String key, long amount, Exp map) {
        Exp present = Exp.eq(MapExp.getByKey(MapReturnType.COUNT, Exp.Type.INT, Exp.val(key), map), Exp.val(1));
        return Exp.cond(present, MapExp.increment(MAP_POLICY, Exp.val(key), Exp.val(-amount), map), map);
    }

    private static CounterResult deniedOnNewAccount(List<Counter> counters) {
        Map<Counter, Long> zeros = new HashMap<>();
        counters.forEach(counter -> zeros.put(counter, 0L));
        return new CounterResult(false, zeros);
    }

    private static String readBinName(int index) {
        return "b" + index;
    }

    // ---- expressions -------------------------------------------------------------------------

    private static Exp allLimitsHold(List<CounterLimit> limits, Windows w) {
        List<Exp> checks = limits.stream()
                .map(l -> Exp.le(Exp.add(currentValue(l.counter(), w), Exp.val(l.increment())), Exp.val(l.limit())))
                .toList();
        return switch (checks.size()) {
            case 0 -> Exp.val(true);
            case 1 -> checks.getFirst();
            default -> Exp.and(checks.toArray(Exp[]::new));
        };
    }

    private static Exp currentValue(Counter counter, Windows w) {
        return switch (counter) {
            case DailyAmount d -> mapValueOrZero(DAY_BIN, key(w.dayKey(), d.channel()));
            case MonthlyAmount m -> mapValueOrZero(MONTH_BIN, key(w.monthKey(), m.channel()));
            case RecentCount r -> recentCount(w.velocityWindowStart(r.windowMinutes()), w.epochMinute() + 1);
        };
    }

    private static String key(String windowKey, Channel channel) {
        return channel == null ? windowKey : Windows.channelKey(windowKey, channel.name());
    }

    /** map[key], or 0 when the bin (new account) or the key (first txn of the window) does not exist. */
    private static Exp mapValueOrZero(String bin, String key) {
        Exp map = Exp.mapBin(bin);
        Exp present = Exp.and(
                Exp.binExists(bin),
                Exp.eq(MapExp.getByKey(MapReturnType.COUNT, Exp.Type.INT, Exp.val(key), map), Exp.val(1)));
        return Exp.cond(
                present, MapExp.getByKey(MapReturnType.VALUE, Exp.Type.INT, Exp.val(key), map),
                Exp.val(0));
    }

    /** Number of minute entries in [fromMinute, toMinuteExclusive), or 0 for a new account. */
    private static Exp recentCount(long fromMinute, long toMinuteExclusive) {
        return Exp.cond(
                Exp.binExists(MINS_BIN),
                ListExp.getByValueRange(
                        ListReturnType.COUNT, Exp.val(fromMinute), Exp.val(toMinuteExclusive), Exp.listBin(MINS_BIN)),
                Exp.val(0));
    }

    private static Operation guardedWrite(String bin, Exp newValue) {
        // EVAL_NO_FAIL: when _ok is false the expression yields 'unknown' and the write is silently skipped.
        return ExpOperation.write(bin, Exp.build(Exp.cond(Exp.boolBin(OK_BIN), newValue, Exp.unknown())),
                ExpWriteFlags.EVAL_NO_FAIL);
    }

    private static Exp newDayMap(Windows w, Channel channel, long amount) {
        Exp incremented = incrementTotalAndChannel(mapOrEmpty(DAY_BIN), w.dayKey(), channel, amount);
        return MapExp.removeByKeyRange(
                MapReturnType.NONE, null, Exp.val(w.prevDayKey()), incremented);
    }

    private static Exp newMonthMap(Windows w, Channel channel, long amount) {
        Exp incremented = incrementTotalAndChannel(mapOrEmpty(MONTH_BIN), w.monthKey(), channel, amount);
        return MapExp.removeByKeyRange(
                MapReturnType.NONE, null, Exp.val(w.prevMonthKey()), incremented);
    }

    private static Exp incrementTotalAndChannel(Exp map, String windowKey, Channel channel, long amount) {
        Exp total = MapExp.increment(MAP_POLICY, Exp.val(windowKey), Exp.val(amount), map);
        return MapExp.increment(
                MAP_POLICY, Exp.val(Windows.channelKey(windowKey, channel.name())), Exp.val(amount), total);
    }

    private static Exp newMinuteList(Windows w) {
        Exp appended = ListExp.append(
                LIST_POLICY, Exp.val(w.epochMinute()), listOrEmpty(MINS_BIN));
        return ListExp.removeByValueRange(
                ListReturnType.NONE, null, Exp.val(w.minuteTrimCutoff()), appended);
    }

    private static Exp mapOrEmpty(String bin) {
        return Exp.cond(Exp.binExists(bin), Exp.mapBin(bin), Exp.val(new TreeMap<>()));
    }

    private static Exp listOrEmpty(String bin) {
        return Exp.cond(Exp.binExists(bin), Exp.listBin(bin), Exp.val(new ArrayList<>()));
    }
}
