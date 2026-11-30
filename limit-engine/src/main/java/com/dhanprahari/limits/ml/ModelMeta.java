package com.dhanprahari.limits.ml;

import java.util.List;
import java.util.Map;

/**
 * risk-model/models/model-meta.json, written by train.py next to the ONNX file: feature order, FLAG threshold,
 * reason-code rules and held-out metrics. Keeping these with the model means a retrain ships as one unit.
 */
public record ModelMeta(
        String version,
        List<String> features,
        List<String> highRiskMccs,
        double threshold,
        String inputName,
        int probabilityOutput,
        List<ReasonRule> reasonRules,
        Map<String, Object> metrics) {

    /** Feature {@code index} above {@code above} explains a high score with {@code code}; sorted by importance. */
    public record ReasonRule(String feature, int index, double above, String code, double importance) {
    }
}
