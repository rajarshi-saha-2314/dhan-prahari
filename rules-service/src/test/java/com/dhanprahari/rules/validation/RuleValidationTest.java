package com.dhanprahari.rules.validation;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

/** contracts/rule-schema.json accepts every valid rule shape and rejects malformed ones with a reason. */
class RuleValidationTest {

    private final RuleSchemaValidator validator = new RuleSchemaValidator();
    private final JsonMapper mapper = JsonMapper.builder().build();

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"ruleId\":\"daily-total\",\"type\":\"AMOUNT_PER_DAY\",\"limitPaise\":20000000}",
            "{\"ruleId\":\"daily-upi\",\"type\":\"AMOUNT_PER_DAY\",\"channel\":\"UPI\",\"limitPaise\":10000000}",
            "{\"ruleId\":\"monthly-total\",\"type\":\"AMOUNT_PER_MONTH\",\"limitPaise\":1,\"enabled\":false}",
            "{\"ruleId\":\"velocity-10m\",\"type\":\"VELOCITY\",\"maxCount\":5,\"windowMinutes\":10}",
            "{\"ruleId\":\"block-gambling\",\"type\":\"MERCHANT_CATEGORY\",\"blockedCategories\":[\"7995\"]}"
    })
    void validRulesPass(String json) {
        assertThat(validator.validate(mapper.readTree(json))).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"type\":\"AMOUNT_PER_DAY\",\"limitPaise\":1}",                                         // no ruleId
            "{\"ruleId\":\"Bad Id\",\"type\":\"AMOUNT_PER_DAY\",\"limitPaise\":1}",                    // bad id
            "{\"ruleId\":\"x\",\"type\":\"AMOUNT_PER_WEEK\",\"limitPaise\":1}",                        // unknown type
            "{\"ruleId\":\"x\",\"type\":\"AMOUNT_PER_DAY\"}",                                          // missing limit
            "{\"ruleId\":\"x\",\"type\":\"AMOUNT_PER_DAY\",\"limitPaise\":0}",                         // non-positive
            "{\"ruleId\":\"x\",\"type\":\"AMOUNT_PER_DAY\",\"limitPaise\":10.5}",                      // not integer paise
            "{\"ruleId\":\"x\",\"type\":\"AMOUNT_PER_DAY\",\"limitPaise\":1,\"maxCount\":5}",          // foreign field
            "{\"ruleId\":\"x\",\"type\":\"VELOCITY\",\"maxCount\":5,\"windowMinutes\":61}",            // window > 60
            "{\"ruleId\":\"x\",\"type\":\"VELOCITY\",\"maxCount\":5,\"windowMinutes\":10,\"channel\":\"UPI\"}",
            "{\"ruleId\":\"x\",\"type\":\"MERCHANT_CATEGORY\",\"blockedCategories\":[\"79\"]}",       // bad MCC
            "{\"ruleId\":\"x\",\"type\":\"AMOUNT_PER_DAY\",\"limitPaise\":1,\"limitPaisa\":1}"         // typo field
    })
    void invalidRulesAreRejectedWithAReason(String json) {
        assertThat(validator.validate(mapper.readTree(json))).isNotEmpty();
    }
}
