package com.dhanprahari.limits.rules;

import com.dhanprahari.common.dto.AuthorizeRequest;
import com.dhanprahari.limits.rules.types.CounterRule;
import com.dhanprahari.limits.rules.types.LimitRule;
import com.dhanprahari.limits.rules.types.MerchantCategoryRule;
import java.util.ArrayList;
import java.util.List;

/** Immutable snapshot of the active rules, pre-split by family so the hot path does no type checks. */
public record RuleSet(List<CounterRule> counterRules, List<MerchantCategoryRule> merchantCategoryRules) {

    public RuleSet {
        counterRules = List.copyOf(counterRules);
        merchantCategoryRules = List.copyOf(merchantCategoryRules);
    }

    public static RuleSet of(List<LimitRule> rules) {
        List<CounterRule> counter = new ArrayList<>();
        List<MerchantCategoryRule> mcc = new ArrayList<>();
        for (LimitRule rule : rules) {
            switch (rule) {
                case CounterRule c -> counter.add(c);
                case MerchantCategoryRule m -> mcc.add(m);
            }
        }
        return new RuleSet(counter, mcc);
    }

    public List<CounterRule> counterRulesFor(AuthorizeRequest request) {
        return counterRules.stream().filter(r -> r.appliesTo(request)).toList();
    }
}
