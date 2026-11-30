package com.dhanprahari.copilot.rules;

import com.dhanprahari.common.Decision;
import com.dhanprahari.common.events.DecisionEvent;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import tools.jackson.databind.JsonNode;

/**
 * "What would this rule have done?" Replays past decisions in time order through the drafted rule, the same way
 * limit-engine enforces it (IST calendar day/month, minute-granular velocity, a denied payment consumes nothing).
 * Only payments that actually went through (ALLOW/FLAG) are replayed; already-denied ones are skipped.
 * The rule is evaluated on its own, not combined with the rules already live.
 */
public class BacktestService {

    private static final int SAMPLE_SIZE = 5;

    private final ZoneId zone;

    public BacktestService(ZoneId zone) {
        this.zone = zone;
    }

    public BacktestResult run(JsonNode rule, List<DecisionEvent> history) {
        String type = rule.get("type").asString();
        String channel = rule.hasNonNull("channel") ? rule.get("channel").asString() : null;
        Map<String, Long> spent = new HashMap<>();
        Map<String, Deque<Long>> minutes = new HashMap<>();
        Set<String> blocked = new HashSet<>();
        if (rule.has("blockedCategories")) {
            rule.get("blockedCategories").forEach(c -> blocked.add(c.asString()));
        }

        int evaluated = 0;
        List<String> sample = new ArrayList<>();
        Set<String> accounts = new HashSet<>();
        Map<Integer, Integer> byHour = new TreeMap<>();
        List<DecisionEvent> ordered = history.stream()
                .filter(d -> d.decision() != Decision.DENY)
                .sorted(Comparator.comparing(DecisionEvent::decidedAt))
                .toList();
        for (DecisionEvent d : ordered) {
            evaluated++;
            boolean deny = switch (type) {
                case "AMOUNT_PER_DAY" -> amountWouldBreach(d, channel, rule.get("limitPaise").asLong(), spent,
                        LocalDate.ofInstant(d.decidedAt(), zone).toString());
                case "AMOUNT_PER_MONTH" -> amountWouldBreach(d, channel, rule.get("limitPaise").asLong(), spent,
                        YearMonth.from(d.decidedAt().atZone(zone)).toString());
                case "VELOCITY" -> velocityWouldBreach(d, rule.get("maxCount").asInt(),
                        rule.get("windowMinutes").asInt(), minutes);
                case "MERCHANT_CATEGORY" -> blocked.contains(d.merchantCategory());
                default -> throw new IllegalArgumentException("Unknown rule type " + type);
            };
            if (deny) {
                accounts.add(d.accountId());
                byHour.merge(d.decidedAt().atZone(zone).getHour(), 1, Integer::sum);
                if (sample.size() < SAMPLE_SIZE) {
                    sample.add(d.txnId());
                }
            }
        }
        int wouldDeny = byHour.values().stream().mapToInt(Integer::intValue).sum();
        return new BacktestResult(evaluated, wouldDeny, evaluated == 0 ? 0.0 : (double) wouldDeny / evaluated,
                accounts.size(), byHour, sample);
    }

    private static boolean amountWouldBreach(DecisionEvent d, String channel, long limit, Map<String, Long> spent,
                                             String window) {
        if (channel != null && !channel.equals(d.channel().name())) {
            return false;
        }
        String key = d.accountId() + "|" + window;
        long before = spent.getOrDefault(key, 0L);
        if (before + d.amountPaise() > limit) {
            return true; // denied: consumes nothing, like the engine
        }
        spent.put(key, before + d.amountPaise());
        return false;
    }

    private static boolean velocityWouldBreach(DecisionEvent d, int maxCount, int windowMinutes,
                                               Map<String, Deque<Long>> minutes) {
        long minute = d.decidedAt().getEpochSecond() / 60;
        Deque<Long> recent = minutes.computeIfAbsent(d.accountId(), k -> new ArrayDeque<>());
        while (!recent.isEmpty() && recent.peekFirst() < minute - windowMinutes + 1) {
            recent.pollFirst();
        }
        if (recent.size() + 1 > maxCount) {
            return true;
        }
        recent.addLast(minute);
        return false;
    }

    /** @param wouldDenyByHourIst IST hour → payments the rule would have denied */
    public record BacktestResult(int evaluated, int wouldDeny, double wouldDenyRate, int accountsAffected,
                                 Map<Integer, Integer> wouldDenyByHourIst, List<String> sampleTxnIds) {
    }
}
