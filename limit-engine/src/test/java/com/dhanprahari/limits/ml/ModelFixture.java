package com.dhanprahari.limits.ml;

import java.io.InputStream;
import java.time.ZoneId;
import java.util.HashSet;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.databind.json.JsonMapper;

/** Loads the real trained model from src/main/resources/ml (the artefacts train.py ships). */
final class ModelFixture {

    private ModelFixture() {
    }

    static ModelMeta meta() throws Exception {
        try (InputStream in = new ClassPathResource("ml/model-meta.json").getInputStream()) {
            return JsonMapper.builder().build().readValue(in, ModelMeta.class);
        }
    }

    static OnnxRiskScorer scorer(ModelMeta meta) throws Exception {
        try (InputStream in = new ClassPathResource("ml/risk-model.onnx").getInputStream()) {
            return new OnnxRiskScorer(in.readAllBytes(), meta.inputName(), meta.probabilityOutput());
        }
    }

    static OnnxRiskAssessor assessor() throws Exception {
        ModelMeta meta = meta();
        return new OnnxRiskAssessor(new FeatureBuilder(new HashSet<>(meta.highRiskMccs()), ZoneId.of("Asia/Kolkata")),
                scorer(meta), new ReasonCodeMapper(meta.reasonRules(), meta.version()), meta.threshold());
    }
}
