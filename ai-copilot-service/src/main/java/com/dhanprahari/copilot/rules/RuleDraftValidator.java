package com.dhanprahari.copilot.rules;

import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Guardrail between the LLM and everything else: model output must be ONE JSON object that passes
 * contracts/rule-schema.json (the same contract rules-service enforces). Invalid output is rejected with the
 * reasons; it is never repaired silently.
 */
public class RuleDraftValidator {

    private final Schema schema;
    private final JsonMapper mapper;

    public RuleDraftValidator(JsonMapper mapper) {
        this.mapper = mapper;
        try (InputStream in = new ClassPathResource("contracts/rule-schema.json").getInputStream()) {
            this.schema = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12)
                    .getSchema(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException("rule-schema.json missing from classpath", e);
        }
    }

    public Result validate(String llmOutput) {
        JsonNode rule;
        try {
            rule = mapper.readTree(stripCodeFence(llmOutput));
        } catch (JacksonException e) {
            return new Result(null, List.of("output is not valid JSON: " + e.getOriginalMessage()));
        }
        if (rule == null || !rule.isObject()) {
            return new Result(null, List.of("output must be a single JSON object"));
        }
        List<String> errors = schema.validate(rule).stream()
                .map(err -> err.getInstanceLocation() + ": " + err.getMessage()).toList();
        return new Result(rule, errors);
    }

    /** Models often wrap JSON in ```json fences despite instructions; unwrapping is formatting, not repair. */
    static String stripCodeFence(String text) {
        String t = text == null ? "" : text.strip();
        if (t.startsWith("```")) {
            int firstNewline = t.indexOf('\n');
            int closing = t.lastIndexOf("```");
            if (firstNewline > 0 && closing > firstNewline) {
                return t.substring(firstNewline + 1, closing).strip();
            }
        }
        return t;
    }

    public record Result(JsonNode rule, List<String> errors) {
        public boolean valid() {
            return rule != null && errors.isEmpty();
        }
    }
}
