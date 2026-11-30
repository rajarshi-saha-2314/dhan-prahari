package com.dhanprahari.limits.ml;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.dhanprahari.common.Channel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * D3 proof (training/serving skew): Java FeatureBuilder produces the same vectors as risk-model/features.py
 * for the 50 fixtures Python generated in contracts/feature-fixtures.json.
 */
class FeatureParityTest {

    @Test
    void javaFeaturesMatchPythonFeatures() throws Exception {
        JsonNode fixtures = JsonMapper.builder().build()
                .readTree(Files.readString(Path.of("..", "contracts", "feature-fixtures.json")));
        FeatureBuilder builder = new FeatureBuilder(Set.of("4829", "6051", "6540", "5732", "5944"),
                ZoneId.of("Asia/Kolkata"));

        assertThat(fixtures.get("features")).hasSize(FeatureBuilder.FEATURE_COUNT);
        List<JsonNode> cases = fixtures.get("cases").valueStream().toList();
        assertThat(cases).hasSize(50);
        for (JsonNode c : cases) {
            JsonNode in = c.get("input");
            double[] actual = builder.build(in.get("amountPaise").asLong(), in.get("velocity10m").asLong(),
                    in.get("dailySpentPaise").asLong(), in.get("hourIst").asInt(),
                    Channel.valueOf(in.get("channel").asString()), in.get("mcc").asString());
            JsonNode expected = c.get("expected");
            for (int i = 0; i < FeatureBuilder.FEATURE_COUNT; i++) {
                assertThat(actual[i]).as("feature %d of %s", i, in).isCloseTo(expected.get(i).asDouble(), within(1e-9));
            }
        }
    }
}
