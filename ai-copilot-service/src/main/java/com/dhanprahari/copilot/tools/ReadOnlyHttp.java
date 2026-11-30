package com.dhanprahari.copilot.tools;

import org.springframework.web.client.RestClient;

/**
 * The ONLY way copilot tools can reach other services: an HTTP GET. There is deliberately no post/put/delete,
 * so a tool cannot change anything even if the model asks it to (CopilotToolsReadOnlyTest checks this).
 */
public interface ReadOnlyHttp {

    String get(String pathAndQuery);

    static ReadOnlyHttp of(RestClient client) {
        return path -> client.get().uri(path).retrieve().body(String.class);
    }
}
