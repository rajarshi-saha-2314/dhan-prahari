package com.dhanprahari.limits.config;

import com.dhanprahari.limits.ml.FeatureBuilder;
import com.dhanprahari.limits.ml.ModelMeta;
import com.dhanprahari.limits.ml.OnnxRiskAssessor;
import com.dhanprahari.limits.ml.OnnxRiskScorer;
import com.dhanprahari.limits.ml.ReasonCodeMapper;
import com.dhanprahari.limits.ml.RiskAssessor;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashSet;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.databind.json.JsonMapper;

/** Loads the ONNX model + metadata once at startup. {@code limits.ml.enabled=false} switches scoring off. */
@Configuration(proxyBeanMethods = false)
public class OnnxConfig {

    private static final Logger log = LoggerFactory.getLogger(OnnxConfig.class);

    @Bean
    RiskAssessor riskAssessor(@Value("${limits.ml.enabled:true}") boolean enabled, LimitEngineProperties properties,
                              JsonMapper mapper) throws IOException {
        if (!enabled) {
            log.info("ML risk scoring disabled");
            return RiskAssessor.disabled();
        }
        ModelMeta meta;
        try (InputStream in = new ClassPathResource("ml/model-meta.json").getInputStream()) {
            meta = mapper.readValue(in, ModelMeta.class);
        }
        if (meta.features().size() != FeatureBuilder.FEATURE_COUNT) {
            throw new IllegalStateException("Model expects " + meta.features().size() + " features, FeatureBuilder builds "
                    + FeatureBuilder.FEATURE_COUNT + " (contracts/features.yaml drift)");
        }
        byte[] model;
        try (InputStream in = new ClassPathResource("ml/risk-model.onnx").getInputStream()) {
            model = in.readAllBytes();
        }
        log.info("Loaded {} (threshold {}, metrics {})", meta.version(), meta.threshold(), meta.metrics());
        return new OnnxRiskAssessor(
                new FeatureBuilder(new HashSet<>(meta.highRiskMccs()), properties.zone()),
                new OnnxRiskScorer(model, meta.inputName(), meta.probabilityOutput()),
                new ReasonCodeMapper(meta.reasonRules(), meta.version()),
                meta.threshold());
    }
}
