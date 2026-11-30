package com.dhanprahari.copilot.rules;

import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

/** Publishes an APPROVED rule through rules-service (which validates it again, versions, audits, broadcasts). */
public class RulesClient {

    private final RestClient rules;

    public RulesClient(RestClient rules) {
        this.rules = rules;
    }

    public JsonNode create(JsonNode rule, String approvedBy) {
        return rules.post().uri("/rules")
                .header("X-Actor", approvedBy)
                .contentType(MediaType.APPLICATION_JSON)
                .body(rule)
                .retrieve()
                .body(JsonNode.class);
    }
}
