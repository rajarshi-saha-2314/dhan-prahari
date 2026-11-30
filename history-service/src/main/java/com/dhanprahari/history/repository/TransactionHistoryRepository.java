package com.dhanprahari.history.repository;

import com.datastax.oss.driver.api.core.CqlSession;
import com.datastax.oss.driver.api.core.cql.BoundStatement;
import com.datastax.oss.driver.api.core.cql.PreparedStatement;
import com.datastax.oss.driver.api.core.cql.ResultSet;
import com.datastax.oss.driver.api.core.cql.Row;
import com.dhanprahari.common.events.DecisionEvent;
import com.dhanprahari.common.events.OutcomeEvent;
import java.nio.ByteBuffer;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.function.Function;
import tools.jackson.databind.json.JsonMapper;

/**
 * Repository over the two query tables (prepared statements on the raw driver).
 *
 * <p><b>Idempotency:</b> in Cassandra every INSERT/UPDATE is an upsert on the primary key. A redelivered event
 * rewrites the same row with the same values, so duplicates are harmless without any dedupe table. Decision
 * and outcome write DIFFERENT columns of the same row, so their arrival order does not matter either.
 * (A counter table, by contrast, would double count on redelivery, so aggregates live in Kafka Streams.)
 */
public class TransactionHistoryRepository {

    private static final DateTimeFormatter YYYYMMDD = DateTimeFormatter.ofPattern("yyyyMMdd");

    private final CqlSession session;
    private final ZoneId zone;
    private final JsonMapper mapper;
    private final PreparedStatement insertByAccount;
    private final PreparedStatement insertByMerchant;
    private final PreparedStatement outcomeByAccount;
    private final PreparedStatement outcomeByMerchant;
    private final PreparedStatement selectByAccount;
    private final PreparedStatement selectByMerchant;

    public TransactionHistoryRepository(CqlSession session, ZoneId zone, JsonMapper mapper) {
        this.session = session;
        this.zone = zone;
        this.mapper = mapper;
        SchemaInitializer.apply(session);
        insertByAccount = session.prepare("""
                INSERT INTO dhanprahari.txns_by_account (account_id, yyyymm, ts, txn_id, amount_paise, channel,
                    merchant_id, merchant_category, decision, reasons) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""");
        insertByMerchant = session.prepare("""
                INSERT INTO dhanprahari.txns_by_merchant (merchant_id, yyyymmdd, ts, txn_id, account_id, amount_paise,
                    channel, decision) VALUES (?, ?, ?, ?, ?, ?, ?, ?)""");
        outcomeByAccount = session.prepare("""
                UPDATE dhanprahari.txns_by_account SET outcome = ?, bank = ?, outcome_at = ?
                WHERE account_id = ? AND yyyymm = ? AND ts = ? AND txn_id = ?""");
        outcomeByMerchant = session.prepare("""
                UPDATE dhanprahari.txns_by_merchant SET outcome = ?, bank = ?
                WHERE merchant_id = ? AND yyyymmdd = ? AND ts = ? AND txn_id = ?""");
        selectByAccount = session.prepare(
                "SELECT * FROM dhanprahari.txns_by_account WHERE account_id = ? AND yyyymm = ?");
        selectByMerchant = session.prepare(
                "SELECT * FROM dhanprahari.txns_by_merchant WHERE merchant_id = ? AND yyyymmdd = ?");
    }

    public void saveDecision(DecisionEvent e) {
        Instant ts = e.decidedAt();
        session.execute(insertByAccount.bind(e.accountId(), yyyymm(ts), ts, e.txnId(), e.amountPaise(),
                e.channel().name(), e.merchantId(), e.merchantCategory(), e.decision().name(),
                mapper.writeValueAsString(e.reasons())));
        session.execute(insertByMerchant.bind(e.merchantId(), yyyymmdd(ts), ts, e.txnId(), e.accountId(),
                e.amountPaise(), e.channel().name(), e.decision().name()));
    }

    public void saveOutcome(OutcomeEvent e) {
        Instant ts = e.decidedAt(); // the row is keyed by decision time
        session.execute(outcomeByAccount.bind(e.outcome().name(), e.bank(), e.occurredAt(),
                e.accountId(), yyyymm(ts), ts, e.txnId()));
        session.execute(outcomeByMerchant.bind(e.outcome().name(), e.bank(),
                e.merchantId(), yyyymmdd(ts), ts, e.txnId()));
    }

    /** One account-month (a single partition), newest first, driver-side paging. */
    public Page<AccountTxn> findByAccount(String accountId, YearMonth month, int pageSize, String pageToken) {
        int key = month.getYear() * 100 + month.getMonthValue();
        return page(selectByAccount.bind(accountId, key), pageSize, pageToken, row -> new AccountTxn(
                row.getString("txn_id"), row.getInstant("ts"), row.getLong("amount_paise"), row.getString("channel"),
                row.getString("merchant_id"), row.getString("merchant_category"), row.getString("decision"),
                row.getString("reasons"), row.getString("outcome"), row.getString("bank"), row.getInstant("outcome_at")));
    }

    public Page<MerchantTxn> findByMerchant(String merchantId, LocalDate day, int pageSize, String pageToken) {
        return page(selectByMerchant.bind(merchantId, Integer.parseInt(day.format(YYYYMMDD))), pageSize, pageToken,
                row -> new MerchantTxn(row.getString("txn_id"), row.getInstant("ts"), row.getString("account_id"),
                        row.getLong("amount_paise"), row.getString("channel"), row.getString("decision"),
                        row.getString("outcome"), row.getString("bank")));
    }

    /**
     * Cassandra paging: the driver returns an opaque paging state after each page; we hand it to the client as
     * a URL-safe token and resume from it. No OFFSET scans, so page N costs the same as page 1.
     */
    private <T> Page<T> page(BoundStatement statement, int pageSize, String pageToken, Function<Row, T> mapper) {
        BoundStatement paged = statement.setPageSize(pageSize);
        if (pageToken != null && !pageToken.isBlank()) {
            paged = paged.setPagingState(ByteBuffer.wrap(Base64.getUrlDecoder().decode(pageToken)));
        }
        ResultSet rs = session.execute(paged);
        List<T> items = new ArrayList<>(pageSize);
        int available = rs.getAvailableWithoutFetching();
        for (int i = 0; i < available; i++) {
            items.add(mapper.apply(rs.one()));
        }
        ByteBuffer next = rs.getExecutionInfo().getPagingState();
        String nextToken = null;
        if (next != null) {
            byte[] bytes = new byte[next.remaining()];
            next.duplicate().get(bytes);
            nextToken = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        }
        return new Page<>(items, nextToken);
    }

    private int yyyymm(Instant ts) {
        LocalDate d = LocalDate.ofInstant(ts, zone);
        return d.getYear() * 100 + d.getMonthValue();
    }

    private int yyyymmdd(Instant ts) {
        return Integer.parseInt(LocalDate.ofInstant(ts, zone).format(YYYYMMDD));
    }

    public record Page<T>(List<T> items, String nextPageToken) {
    }

    /** {@code reasons} is the JSON array as stored, e.g. [{"code":"DAILY_LIMIT_EXCEEDED","ruleId":"daily-upi"}]. */
    public record AccountTxn(String txnId, Instant ts, long amountPaise, String channel, String merchantId,
                             String merchantCategory, String decision, String reasons, String outcome, String bank,
                             Instant outcomeAt) {
    }

    public record MerchantTxn(String txnId, Instant ts, String accountId, long amountPaise, String channel,
                              String decision, String outcome, String bank) {
    }
}
