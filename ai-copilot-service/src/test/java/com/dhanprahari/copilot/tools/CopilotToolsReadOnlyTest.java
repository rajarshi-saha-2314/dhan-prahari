package com.dhanprahari.copilot.tools;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.ai.tool.annotation.Tool;

/**
 * D12 guardrail: the copilot's tools cannot change anything. Structurally, they hold only read-only
 * dependencies (GET-only HTTP, an offset reader); behaviourally, invoking every tool issues only GETs.
 */
class CopilotToolsReadOnlyTest {

    private static final Set<Class<?>> READ_ONLY_DEPENDENCIES = Set.of(ReadOnlyHttp.class, ConsumerLagReader.class);

    @Test
    void toolsDependOnlyOnReadOnlyCapabilities() {
        for (Field field : CopilotTools.class.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers()) || field.getName().equals("trace")) {
                continue;
            }
            assertThat(READ_ONLY_DEPENDENCIES).as("field %s", field.getName()).contains(field.getType());
        }
        // ReadOnlyHttp exposes exactly one abstract operation: get.
        List<String> abstractMethods = Arrays.stream(ReadOnlyHttp.class.getDeclaredMethods())
                .filter(m -> Modifier.isAbstract(m.getModifiers())).map(Method::getName).toList();
        assertThat(abstractMethods).containsExactly("get");
    }

    @Test
    void everyToolOnlyIssuesGetsAndIsTraced() throws Exception {
        List<String> requests = new ArrayList<>();
        ReadOnlyHttp recording = path -> {
            requests.add("GET " + path);
            return "{}";
        };
        ConsumerLagReader lag = mock(ConsumerLagReader.class);
        when(lag.lagByGroup()).thenReturn(Map.of("history-service", 0L));
        CopilotTools tools = new CopilotTools(recording, recording, lag);

        List<Method> toolMethods = Arrays.stream(CopilotTools.class.getMethods())
                .filter(m -> m.isAnnotationPresent(Tool.class)).toList();
        assertThat(toolMethods).hasSize(4);
        for (Method m : toolMethods) {
            Object[] args = Arrays.stream(m.getParameterTypes()).map(t -> t == int.class ? (Object) 5 : null).toArray();
            m.invoke(tools, args);
        }

        assertThat(requests).allMatch(r -> r.startsWith("GET "));
        assertThat(requests).containsExactlyInAnyOrder("GET /metrics/live", "GET /alerts/recent?limit=5",
                "GET /rules/changes?minutes=5");
        assertThat(tools.trace()).hasSize(4);
    }

    @Test
    void toolFailuresAreReportedToTheModelInsteadOfThrown() {
        ReadOnlyHttp broken = path -> {
            throw new IllegalStateException("dashboard-api down");
        };
        CopilotTools tools = new CopilotTools(broken, broken, mock(ConsumerLagReader.class));
        assertThat(tools.liveMetrics()).isEqualTo("tool error: dashboard-api down");
    }
}
