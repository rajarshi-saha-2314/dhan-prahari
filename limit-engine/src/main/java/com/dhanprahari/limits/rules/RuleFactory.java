package com.dhanprahari.limits.rules;

import com.dhanprahari.limits.counters.WindowCalculator;
import com.dhanprahari.limits.rules.types.AmountPerDayRule;
import com.dhanprahari.limits.rules.types.AmountPerMonthRule;
import com.dhanprahari.limits.rules.types.LimitRule;
import com.dhanprahari.limits.rules.types.MerchantCategoryRule;
import com.dhanprahari.limits.rules.types.VelocityRule;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Factory: turns a {@link RuleDefinition} into its Strategy. Invalid definitions are rejected with a
 * message naming the rule and the problem, never silently defaulted: a wrong limit is a customer-facing
 * incident.
 */
public class RuleFactory {

    private static final Pattern RULE_ID = Pattern.compile("[a-z0-9][a-z0-9-]{0,63}");
    private static final Pattern MCC = Pattern.compile("\\d{4}");

    public LimitRule create(RuleDefinition d) {
        require(d.ruleId() != null && RULE_ID.matcher(d.ruleId()).matches(), d,
                "ruleId must match " + RULE_ID.pattern());
        require(d.type() != null, d, "type is required");
        return switch (d.type()) {
            case AMOUNT_PER_DAY -> {
                requireAmountRuleShape(d);
                yield new AmountPerDayRule(d.ruleId(), d.channel(), d.limitPaise());
            }
            case AMOUNT_PER_MONTH -> {
                requireAmountRuleShape(d);
                yield new AmountPerMonthRule(d.ruleId(), d.channel(), d.limitPaise());
            }
            case VELOCITY -> {
                require(d.maxCount() != null && d.maxCount() > 0, d, "maxCount must be > 0");
                require(d.windowMinutes() != null && d.windowMinutes() >= 1
                                && d.windowMinutes() <= WindowCalculator.MAX_VELOCITY_WINDOW_MINUTES, d,
                        "windowMinutes must be 1.." + WindowCalculator.MAX_VELOCITY_WINDOW_MINUTES);
                require(d.channel() == null && d.limitPaise() == null && d.blockedCategories() == null, d,
                        "VELOCITY allows only maxCount and windowMinutes (it counts all channels)");
                yield new VelocityRule(d.ruleId(), d.maxCount(), d.windowMinutes());
            }
            case MERCHANT_CATEGORY -> {
                require(d.blockedCategories() != null && !d.blockedCategories().isEmpty(), d,
                        "blockedCategories must be non-empty");
                require(d.blockedCategories().stream().allMatch(c -> c != null && MCC.matcher(c).matches()), d,
                        "blockedCategories must be 4-digit codes");
                require(d.channel() == null && d.limitPaise() == null && d.maxCount() == null
                        && d.windowMinutes() == null, d, "MERCHANT_CATEGORY allows only blockedCategories");
                yield new MerchantCategoryRule(d.ruleId(), Set.copyOf(d.blockedCategories()));
            }
        };
    }

    /** Builds all enabled rules. Rule ids must be unique across the whole set, disabled rules included. */
    public List<LimitRule> createAll(List<RuleDefinition> definitions) {
        Set<String> seen = new HashSet<>();
        for (RuleDefinition d : definitions) {
            if (d.ruleId() != null && !seen.add(d.ruleId())) {
                throw new InvalidRuleException("Duplicate ruleId '" + d.ruleId() + "'");
            }
        }
        return definitions.stream().filter(RuleDefinition::isEnabled).map(this::create).toList();
    }

    private static void requireAmountRuleShape(RuleDefinition d) {
        require(d.limitPaise() != null && d.limitPaise() > 0, d, "limitPaise must be > 0");
        require(d.maxCount() == null && d.windowMinutes() == null && d.blockedCategories() == null, d,
                d.type() + " allows only limitPaise and an optional channel");
    }

    private static void require(boolean condition, RuleDefinition d, String message) {
        if (!condition) {
            throw new InvalidRuleException("Invalid rule '" + d.ruleId() + "': " + message);
        }
    }
}
