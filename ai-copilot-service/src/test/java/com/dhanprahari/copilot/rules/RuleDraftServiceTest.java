package com.dhanprahari.copilot.rules;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.dhanprahari.common.Channel;
import com.dhanprahari.common.Decision;
import com.dhanprahari.common.events.DecisionEvent;
import com.dhanprahari.copilot.audit.LlmCallLog;
import com.dhanprahari.copilot.rules.RuleDraftService.Draft;
import com.dhanprahari.copilot.rules.RuleDraftService.Status;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Rule drafting with a MOCKED ChatModel: the real Groq API is never called in tests. */
class RuleDraftServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-30T10:00:00Z");
    private static final String VALID =
            "{\"ruleId\":\"aeps-daily-1k\",\"type\":\"AMOUNT_PER_DAY\",\"channel\":\"AEPS\",\"limitPaise\":100000}";

    private final ChatModel model = mock(ChatModel.class);
    private final DecisionHistory history = mock(DecisionHistory.class);
    private final RulesClient rules = mock(RulesClient.class);
    private final LlmCallLog log = new LlmCallLog();
    private RuleDraftService service;

    @BeforeEach
    void setUp() {
        // Spring AI 2's ChatClient starts from the model's default options (getOptions().mutate()).
        when(model.getOptions()).thenReturn(ChatOptions.builder().build());
        JsonMapper mapper = JsonMapper.builder().build();
        service = new RuleDraftService(ChatClient.create(model), new RuleDraftValidator(mapper),
                new BacktestService(ZoneId.of("Asia/Kolkata")), history, rules, log, "system prompt", "test-model",
                Duration.ofHours(24), Clock.fixed(NOW, ZoneOffset.UTC));
        when(history.since(any())).thenReturn(List.of(
                aeps("T1", 60_000L), aeps("T2", 60_000L), aeps("T3", 10_000L)));
    }

    @Test
    void validFirstAnswerIsBacktestedAndAwaitsHumanApproval() {
        givenModelAnswers(VALID);

        Draft draft = service.draft("Cap AePS at Rs 1,000 a day");

        assertThat(draft.status()).isEqualTo(Status.PENDING_APPROVAL);
        assertThat(draft.attempts()).isEqualTo(1);
        assertThat(draft.backtest().evaluated()).isEqualTo(3);
        assertThat(draft.backtest().wouldDeny()).isEqualTo(1);   // T2: 600 + 600 > 1,000; T3 still fits
        assertThat(draft.backtest().sampleTxnIds()).containsExactly("T2");
        verify(rules, never()).create(any(), any());             // nothing published without a human
        verify(history).since(NOW.minus(Duration.ofHours(24)));
    }

    @Test
    void invalidAnswerIsRetriedOnceWithTheSchemaErrorsFedBack() {
        givenModelAnswers("{\"ruleId\":\"aeps\",\"type\":\"AMOUNT_PER_DAY\",\"limitRupees\":1000}", VALID);

        Draft draft = service.draft("Cap AePS at Rs 1,000 a day");

        assertThat(draft.status()).isEqualTo(Status.PENDING_APPROVAL);
        assertThat(draft.attempts()).isEqualTo(2);
        ArgumentCaptor<Prompt> prompts = ArgumentCaptor.forClass(Prompt.class);
        verify(model, times(2)).call(prompts.capture());
        String retry = prompts.getAllValues().get(1).getContents();
        assertThat(retry).contains("rejected by the rule schema").contains("limitRupees");
    }

    @Test
    void twoInvalidAnswersAreRejectedWithReasonsAndCannotBeApproved() {
        givenModelAnswers("not json", "still not json");

        Draft draft = service.draft("make it safer");

        assertThat(draft.status()).isEqualTo(Status.REJECTED);
        assertThat(draft.validationErrors()).isNotEmpty();
        assertThat(draft.backtest()).isNull();
        assertThatThrownBy(() -> service.approve(draft.draftId(), "alice")).isInstanceOf(IllegalStateException.class);
        verify(rules, never()).create(any(), any());
        assertThat(log.recent(10)).extracting(LlmCallLog.Entry::outcome).containsOnly("INVALID_OUTPUT");
    }

    @Test
    void approvalPublishesThroughRulesServiceAsTheHuman() {
        givenModelAnswers(VALID);
        Draft draft = service.draft("Cap AePS at Rs 1,000 a day");

        Draft approved = service.approve(draft.draftId(), "alice");

        assertThat(approved.status()).isEqualTo(Status.APPROVED);
        ArgumentCaptor<JsonNode> rule = ArgumentCaptor.forClass(JsonNode.class);
        verify(rules).create(rule.capture(), eq("alice"));
        assertThat(rule.getValue().get("ruleId").asString()).isEqualTo("aeps-daily-1k");
        assertThatThrownBy(() -> service.approve(draft.draftId(), "bob")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void providerFailureIsReportedAndAudited() {
        when(model.call(any(Prompt.class))).thenThrow(new RuntimeException("429 Too Many Requests"));

        assertThatThrownBy(() -> service.draft("anything")).isInstanceOf(CopilotUnavailableException.class);
        assertThat(log.recent(1)).extracting(LlmCallLog.Entry::outcome).containsExactly("ERROR");
    }

    private void givenModelAnswers(String first, String... rest) {
        ChatResponse[] more = new ChatResponse[rest.length];
        for (int i = 0; i < rest.length; i++) {
            more[i] = answer(rest[i]);
        }
        when(model.call(any(Prompt.class))).thenReturn(answer(first), more);
    }

    private static ChatResponse answer(String text) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
    }

    private static DecisionEvent aeps(String txnId, long paise) {
        return new DecisionEvent("e-" + txnId, txnId, "ACC1", paise, Channel.AEPS, "M1", "5411", Decision.ALLOW,
                List.of(), null, NOW.minusSeconds(3600).plusSeconds(Integer.parseInt(txnId.substring(1))));
    }
}
