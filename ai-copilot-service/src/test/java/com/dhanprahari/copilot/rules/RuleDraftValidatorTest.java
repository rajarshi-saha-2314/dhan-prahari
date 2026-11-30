package com.dhanprahari.copilot.rules;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** D10 guardrail: LLM output becomes a rule only if it is one JSON object passing contracts/rule-schema.json. */
class RuleDraftValidatorTest {

    private final RuleDraftValidator validator = new RuleDraftValidator(JsonMapper.builder().build());

    @Test
    void validRulePasses() {
        RuleDraftValidator.Result r = validator.validate(
                "{\"ruleId\":\"aeps-daily-5k\",\"type\":\"AMOUNT_PER_DAY\",\"channel\":\"AEPS\",\"limitPaise\":500000}");
        assertThat(r.valid()).isTrue();
        assertThat(r.rule().get("limitPaise").asLong()).isEqualTo(500_000L);
    }

    @Test
    void markdownFenceIsUnwrappedNotRepaired() {
        assertThat(validator.validate("```json\n{\"ruleId\":\"v\",\"type\":\"VELOCITY\",\"maxCount\":3,"
                + "\"windowMinutes\":5}\n```").valid()).isTrue();
    }

    @Test
    void proseIsRejected() {
        RuleDraftValidator.Result r = validator.validate("Sure! Here is your rule: limit AePS to 5000 rupees.");
        assertThat(r.valid()).isFalse();
        assertThat(r.errors()).singleElement().asString().contains("not valid JSON");
    }

    @Test
    void arrayIsRejected() {
        assertThat(validator.validate("[{\"ruleId\":\"a\"}]").errors()).containsExactly("output must be a single JSON object");
    }

    @Test
    void schemaViolationsAreReportedNotFixed() {
        // Rupees instead of paise as a decimal, plus an invented field: both must be rejected, not coerced.
        RuleDraftValidator.Result r = validator.validate(
                "{\"ruleId\":\"aeps\",\"type\":\"AMOUNT_PER_DAY\",\"limitPaise\":5000.50,\"currency\":\"INR\"}");
        assertThat(r.valid()).isFalse();
        assertThat(r.errors()).hasSizeGreaterThanOrEqualTo(2);
    }

    @Test
    void velocityWindowAboveSixtyIsRejected() {
        assertThat(validator.validate("{\"ruleId\":\"v\",\"type\":\"VELOCITY\",\"maxCount\":3,\"windowMinutes\":120}")
                .valid()).isFalse();
    }
}
