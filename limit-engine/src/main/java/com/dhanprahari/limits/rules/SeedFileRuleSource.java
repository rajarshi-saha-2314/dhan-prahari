package com.dhanprahari.limits.rules;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import org.springframework.core.io.Resource;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/** Reads {@code {"rules": [...]}} from a JSON resource. Unknown fields are rejected: a typo must not be ignored. */
public class SeedFileRuleSource implements RuleSource {

    private final Resource resource;
    private final JsonMapper mapper;

    public SeedFileRuleSource(Resource resource, JsonMapper mapper) {
        this.resource = resource;
        this.mapper = mapper.rebuild().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
    }

    @Override
    public List<RuleDefinition> load() {
        try (InputStream in = resource.getInputStream()) {
            SeedFile file = mapper.readValue(in, SeedFile.class);
            if (file.rules() == null) {
                throw new InvalidRuleException("Seed file " + resource + " has no \"rules\" array");
            }
            return file.rules();
        } catch (IOException | JacksonException e) {
            throw new InvalidRuleException("Cannot read seed rules from " + resource + ": " + e.getMessage(), e);
        }
    }

    private record SeedFile(List<RuleDefinition> rules) {
    }
}
