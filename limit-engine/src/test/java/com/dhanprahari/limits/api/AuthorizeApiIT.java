package com.dhanprahari.limits.api;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.dhanprahari.limits.IntegrationTestSupport;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** Full stack: HTTP -> validation -> seed rules -> real Aerospike -> JSON contract. */
@SpringBootTest
@AutoConfigureMockMvc
class AuthorizeApiIT extends IntegrationTestSupport {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void allowsAndReturnsTheAgreedContract() throws Exception {
        authorize(newAccount(), 600_000L, "UPI", "5411")
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.txnId").isNotEmpty())
                .andExpect(jsonPath("$.decision").value("ALLOW"))
                .andExpect(jsonPath("$.reasons").isEmpty())
                .andExpect(jsonPath("$.riskScore").isEmpty())
                .andExpect(jsonPath("$.decidedAt").value(org.hamcrest.Matchers.endsWith("+05:30")));
    }

    @Test
    void deniesWhenTheUpiDailyLimitWouldBeExceeded() throws Exception {
        String account = newAccount();
        authorize(account, 6_000_000L, "UPI", "5411").andExpect(jsonPath("$.decision").value("ALLOW"));

        // ₹60k + ₹60k > ₹1L UPI daily limit (daily-upi), but within the ₹2L all-channel limit (daily-total).
        authorize(account, 6_000_000L, "UPI", "5411")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.decision").value("DENY"))
                .andExpect(jsonPath("$.reasons.length()").value(1))
                .andExpect(jsonPath("$.reasons[0].code").value("DAILY_LIMIT_EXCEEDED"))
                .andExpect(jsonPath("$.reasons[0].ruleId").value("daily-upi"));
    }

    @Test
    void firstTransactionOfANewAccountAboveTheLimitIsACleanDeny() throws Exception {
        // ₹2L in one UPI txn on an account with no record yet: breaches daily-upi (₹1L) only.
        authorize(newAccount(), 20_000_000L, "UPI", "5411")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.decision").value("DENY"))
                .andExpect(jsonPath("$.reasons.length()").value(1))
                .andExpect(jsonPath("$.reasons[0].ruleId").value("daily-upi"));
    }

    @Test
    void otherChannelsAreNotLimitedByTheUpiRule() throws Exception {
        String account = newAccount();
        authorize(account, 6_000_000L, "UPI", "5411").andExpect(jsonPath("$.decision").value("ALLOW"));
        authorize(account, 6_000_000L, "WALLET", "5411").andExpect(jsonPath("$.decision").value("ALLOW"));
    }

    @Test
    void sixthTransactionInTenMinutesHitsTheVelocityRule() throws Exception {
        String account = newAccount();
        for (int i = 0; i < 5; i++) {
            authorize(account, 100L, "UPI", "5411").andExpect(jsonPath("$.decision").value("ALLOW"));
        }
        authorize(account, 100L, "UPI", "5411")
                .andExpect(jsonPath("$.decision").value("DENY"))
                .andExpect(jsonPath("$.reasons[0].code").value("VELOCITY_LIMIT_EXCEEDED"))
                .andExpect(jsonPath("$.reasons[0].ruleId").value("velocity-10m"));
    }

    @Test
    void blockedMerchantCategoryIsDenied() throws Exception {
        authorize(newAccount(), 100L, "UPI", "7995")
                .andExpect(jsonPath("$.decision").value("DENY"))
                .andExpect(jsonPath("$.reasons[0].code").value("MERCHANT_CATEGORY_BLOCKED"))
                .andExpect(jsonPath("$.reasons[0].ruleId").value("block-gambling"));
    }

    @Test
    void invalidRequestIsAProblemDetailListingEveryBadField() throws Exception {
        String body = """
                {"txnId": "bad id!", "accountId": "", "amountPaise": 0, "channel": "UPI",
                 "merchantId": "M1", "merchantCategory": "54"}
                """;
        mockMvc.perform(post("/authorize").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.errors.txnId").exists())
                .andExpect(jsonPath("$.errors.accountId").exists())
                .andExpect(jsonPath("$.errors.amountPaise").exists())
                .andExpect(jsonPath("$.errors.merchantCategory").value("must be a 4-digit merchant category code"));
    }

    @Test
    void unknownChannelIsAProblemDetail() throws Exception {
        String body = """
                {"txnId": "T1", "accountId": "A1", "amountPaise": 100, "channel": "CHEQUE",
                 "merchantId": "M1", "merchantCategory": "5411"}
                """;
        mockMvc.perform(post("/authorize").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    private ResultActions authorize(String account, long amountPaise, String channel, String mcc) throws Exception {
        String body = """
                {"txnId": "%s", "accountId": "%s", "amountPaise": %d, "channel": "%s",
                 "merchantId": "M0042", "merchantCategory": "%s"}
                """.formatted("T-" + UUID.randomUUID(), account, amountPaise, channel, mcc);
        return mockMvc.perform(post("/authorize").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static String newAccount() {
        return "API-" + UUID.randomUUID();
    }
}
