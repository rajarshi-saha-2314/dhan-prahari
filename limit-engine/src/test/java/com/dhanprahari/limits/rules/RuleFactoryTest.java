package com.dhanprahari.limits.rules;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.dhanprahari.common.Channel;
import com.dhanprahari.limits.rules.RuleDefinition.RuleType;
import com.dhanprahari.limits.rules.types.AmountPerDayRule;
import com.dhanprahari.limits.rules.types.AmountPerMonthRule;
import com.dhanprahari.limits.rules.types.LimitRule;
import com.dhanprahari.limits.rules.types.MerchantCategoryRule;
import com.dhanprahari.limits.rules.types.VelocityRule;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.databind.json.JsonMapper;

class RuleFactoryTest {

    private final RuleFactory factory = new RuleFactory();

    @Test
    void seedFileBuildsOneStrategyPerRule() {
        var source = new SeedFileRuleSource(new ClassPathResource("rules/seed-rules.json"), JsonMapper.builder().build());

        List<LimitRule> rules = factory.createAll(source.load());

        assertThat(rules).containsExactly(
                new AmountPerDayRule("daily-total", null, 20_000_000L),
                new AmountPerDayRule("daily-upi", Channel.UPI, 10_000_000L),
                new AmountPerDayRule("daily-aeps", Channel.AEPS, 1_000_000L),
                new AmountPerMonthRule("monthly-total", null, 100_000_000L),
                new VelocityRule("velocity-10m", 5, 10),
                new MerchantCategoryRule("block-gambling", Set.of("7995")));
    }

    @Test
    void disabledRulesAreSkipped() {
        var disabled = amountRule("daily-total", 100L, false);

        assertThat(factory.createAll(List.of(disabled))).isEmpty();
    }

    @Test
    void rejectsNonPositiveLimit() {
        assertThatThrownBy(() -> factory.create(amountRule("daily-total", 0L, true)))
                .isInstanceOf(InvalidRuleException.class)
                .hasMessageContaining("daily-total").hasMessageContaining("limitPaise must be > 0");
    }

    @Test
    void rejectsVelocityWindowLongerThanRetainedMinutes() {
        var tooLong = new RuleDefinition("v", RuleType.VELOCITY, null, null, 5, 61, null, null);

        assertThatThrownBy(() -> factory.create(tooLong))
                .isInstanceOf(InvalidRuleException.class).hasMessageContaining("windowMinutes must be 1..60");
    }

    @Test
    void rejectsFieldsThatDoNotBelongToTheType() {
        var velocityWithChannel = new RuleDefinition("v", RuleType.VELOCITY, Channel.UPI, null, 5, 10, null, null);

        assertThatThrownBy(() -> factory.create(velocityWithChannel))
                .isInstanceOf(InvalidRuleException.class).hasMessageContaining("counts all channels");
    }

    @Test
    void rejectsBadMerchantCategoryCodes() {
        var bad = new RuleDefinition("m", RuleType.MERCHANT_CATEGORY, null, null, null, null, List.of("79"), null);

        assertThatThrownBy(() -> factory.create(bad))
                .isInstanceOf(InvalidRuleException.class).hasMessageContaining("4-digit");
    }

    @Test
    void rejectsDuplicateRuleIdsEvenWhenOneIsDisabled() {
        var defs = List.of(amountRule("daily-total", 100L, true), amountRule("daily-total", 200L, false));

        assertThatThrownBy(() -> factory.createAll(defs))
                .isInstanceOf(InvalidRuleException.class).hasMessageContaining("Duplicate ruleId 'daily-total'");
    }

    @Test
    void rejectsInvalidRuleId() {
        assertThatThrownBy(() -> factory.create(amountRule("Daily Total", 100L, true)))
                .isInstanceOf(InvalidRuleException.class).hasMessageContaining("ruleId must match");
    }

    @Test
    void seedFileWithUnknownFieldIsRejectedNotIgnored() {
        String json = """
                {"rules": [{"ruleId": "daily-total", "type": "AMOUNT_PER_DAY", "limitPaisa": 100}]}
                """;
        var source = new SeedFileRuleSource(new ByteArrayResource(json.getBytes()), JsonMapper.builder().build());

        assertThatThrownBy(source::load)
                .isInstanceOf(InvalidRuleException.class).hasMessageContaining("limitPaisa");
    }

    private static RuleDefinition amountRule(String id, Long limit, boolean enabled) {
        return new RuleDefinition(id, RuleType.AMOUNT_PER_DAY, null, limit, null, null, null, enabled);
    }
}
