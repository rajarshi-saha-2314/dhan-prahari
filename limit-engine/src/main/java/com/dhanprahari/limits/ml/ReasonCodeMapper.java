package com.dhanprahari.limits.ml;

import com.dhanprahari.common.Reason;
import com.dhanprahari.common.ReasonCode;
import com.dhanprahari.limits.ml.ModelMeta.ReasonRule;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Explains a high score with up to 3 reason codes. Rules come from train.py: features ranked by TreeSHAP
 * importance, each with a cutoff (95th percentile of legitimate traffic). Cheap enough for the hot path:
 * a handful of comparisons, no SHAP computation at request time.
 */
public class ReasonCodeMapper {

    private static final int MAX_REASONS = 3;

    private final List<ReasonRule> rules;
    private final String modelVersion;

    public ReasonCodeMapper(List<ReasonRule> rules, String modelVersion) {
        this.rules = rules.stream().sorted(Comparator.comparingDouble(ReasonRule::importance).reversed()).toList();
        this.modelVersion = modelVersion;
    }

    public List<Reason> reasonsFor(double[] features) {
        Set<ReasonCode> codes = new LinkedHashSet<>();
        for (ReasonRule rule : rules) {
            if (features[rule.index()] > rule.above()) {
                codes.add(ReasonCode.valueOf(rule.code()));
            }
            if (codes.size() == MAX_REASONS) {
                break;
            }
        }
        if (codes.isEmpty()) {
            codes.add(ReasonCode.RISK_MODEL_SCORE); // a combination of signals, none extreme on its own
        }
        List<Reason> reasons = new ArrayList<>();
        codes.forEach(code -> reasons.add(new Reason(code, modelVersion)));
        return reasons;
    }
}
