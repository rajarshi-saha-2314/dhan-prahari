package com.dhanprahari.rules.validation;

import com.networknt.schema.Error;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.databind.JsonNode;

/** Validates a rule against {@code contracts/rule-schema.json} (JSON Schema 2020-12), the shared rule contract. */
public class RuleSchemaValidator {

    private final Schema schema;

    public RuleSchemaValidator() {
        try (InputStream in = new ClassPathResource("contracts/rule-schema.json").getInputStream()) {
            String json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            this.schema = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12).getSchema(json);
        } catch (IOException e) {
            throw new UncheckedIOException("rule-schema.json missing from classpath", e);
        }
    }

    /** @return human-readable violations; empty when the rule is valid */
    public List<String> validate(JsonNode rule) {
        return schema.validate(rule).stream().map(RuleSchemaValidator::describe).toList();
    }

    private static String describe(Error error) {
        return error.getInstanceLocation() + ": " + error.getMessage();
    }
}
