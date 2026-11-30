package com.dhanprahari.limits.rules;

import com.dhanprahari.common.Channel;
import java.util.List;

/**
 * Wire format of one rule (seed file now; the compacted {@code limit.rules} topic in Phase 5).
 * Fields that a type does not use must be absent; {@link RuleFactory} validates per type.
 */
public record RuleDefinition(
        String ruleId,
        RuleType type,
        Channel channel,
        Long limitPaise,
        Integer maxCount,
        Integer windowMinutes,
        List<String> blockedCategories,
        Boolean enabled) {

    public boolean isEnabled() {
        return enabled == null || enabled;
    }

    public enum RuleType {
        AMOUNT_PER_DAY,
        AMOUNT_PER_MONTH,
        VELOCITY,
        MERCHANT_CATEGORY
    }
}
