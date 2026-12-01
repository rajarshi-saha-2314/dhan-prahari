package com.dhanprahari.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

/**
 * Gateway security decisions, end to end through the real filter chain. Downstream services are not running,
 * so an AUTHORISED request ends in a 5xx (connection refused) — what matters is that it is not 401/403.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"DASHBOARD_API_URL=http://localhost:1", "RULES_SERVICE_URL=http://localhost:1",
                "COPILOT_URL=http://localhost:1", "SIMULATOR_URL=http://localhost:1", "HISTORY_SERVICE_URL=http://localhost:1"})
@AutoConfigureWebTestClient
class ApiGatewayApplicationTest {

    @Autowired
    private WebTestClient web;

    @Test
    void noTokenIsUnauthorized() {
        web.get().uri("/api/metrics/live").exchange().expectStatus().isUnauthorized();
    }

    @Test
    void viewerCanReadButNotUseCopilotOrChangeRules() {
        String viewer = token("VIEWER", null);
        assertNotBlocked(web.get().uri("/api/metrics/live").headers(h -> h.setBearerAuth(viewer)).exchange()
                .returnResult(String.class).getStatus());
        web.post().uri("/api/copilot/rules/draft").headers(h -> h.setBearerAuth(viewer))
                .contentType(MediaType.APPLICATION_JSON).bodyValue("{\"request\":\"x\"}")
                .exchange().expectStatus().isForbidden();
        web.post().uri("/api/rules").headers(h -> h.setBearerAuth(viewer))
                .contentType(MediaType.APPLICATION_JSON).bodyValue("{}")
                .exchange().expectStatus().isForbidden();
        web.post().uri("/api/simulator/start").headers(h -> h.setBearerAuth(viewer))
                .contentType(MediaType.APPLICATION_JSON).bodyValue("{}")
                .exchange().expectStatus().isForbidden();
    }

    @Test
    void analystCanUseCopilotAndChangeRules() {
        String analyst = token("ANALYST", "analyst-demo");
        assertNotBlocked(web.get().uri("/api/copilot/llm-calls").headers(h -> h.setBearerAuth(analyst)).exchange()
                .returnResult(String.class).getStatus());
        assertNotBlocked(web.post().uri("/api/rules").headers(h -> h.setBearerAuth(analyst))
                .contentType(MediaType.APPLICATION_JSON).bodyValue("{}").exchange().returnResult(String.class).getStatus());
    }

    @Test
    void internalAuthorizeEndpointIsNeverExposed() {
        String analyst = token("ANALYST", "analyst-demo");
        web.post().uri("/authorize").headers(h -> h.setBearerAuth(analyst))
                .contentType(MediaType.APPLICATION_JSON).bodyValue("{}")
                .exchange().expectStatus().isForbidden();
        web.post().uri("/api/authorize").headers(h -> h.setBearerAuth(analyst))
                .contentType(MediaType.APPLICATION_JSON).bodyValue("{}")
                .exchange().expectStatus().isForbidden();
    }

    @Test
    void sseCanAuthenticateWithAQueryParameterToken() {
        String viewer = token("VIEWER", null);
        web.get().uri("/api/stream").exchange().expectStatus().isUnauthorized();
        assertNotBlocked(web.get().uri("/api/stream?access_token=" + viewer).exchange()
                .returnResult(String.class).getStatus());
    }

    @Test
    void analystTokenNeedsThePassword() {
        web.post().uri("/auth/demo-token").contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("role", "ANALYST", "password", "wrong"))
                .exchange().expectStatus().isUnauthorized();
    }

    @Test
    void corsPreflightFromTheDashboardAllowsTheNgrokHeader() {
        web.options().uri("/api/metrics/live")
                .header("Origin", "http://localhost:5173")
                .header("Access-Control-Request-Method", "GET")
                .header("Access-Control-Request-Headers", "authorization,ngrok-skip-browser-warning")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("Access-Control-Allow-Origin", "http://localhost:5173");
        web.options().uri("/api/metrics/live")
                .header("Origin", "https://evil.example")
                .header("Access-Control-Request-Method", "GET")
                .exchange()
                .expectStatus().isForbidden();
    }

    @Test
    void forgedTokenIsRejected() {
        String forged = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJ4Iiwicm9sZXMiOlsiQU5BTFlTVCJdfQ.c2lnbmF0dXJl";
        web.get().uri("/api/metrics/live").headers(h -> h.setBearerAuth(forged)).exchange()
                .expectStatus().isUnauthorized();
    }

    private String token(String role, String password) {
        Map<?, ?> body = web.post().uri("/auth/demo-token").contentType(MediaType.APPLICATION_JSON)
                .bodyValue(password == null ? Map.of("role", role) : Map.of("role", role, "password", password))
                .exchange().expectStatus().isOk()
                .expectBody(Map.class).returnResult().getResponseBody();
        return (String) body.get("token");
    }

    private static void assertNotBlocked(org.springframework.http.HttpStatusCode status) {
        assertThat(status.value()).isNotIn(HttpStatus.UNAUTHORIZED.value(), HttpStatus.FORBIDDEN.value());
    }
}
