package com.dhanprahari.limits.rules.types;

import com.dhanprahari.common.Reason;
import com.dhanprahari.common.ReasonCode;
import com.dhanprahari.common.dto.AuthorizeRequest;
import java.util.Optional;
import java.util.Set;

/** Blocks merchant category codes (e.g. 7995 gambling). Pure in-memory check, no counter I/O. */
public record MerchantCategoryRule(String ruleId, Set<String> blockedCategories) implements LimitRule {

    public MerchantCategoryRule {
        blockedCategories = Set.copyOf(blockedCategories);
    }

    @Override
    public boolean appliesTo(AuthorizeRequest request) {
        return true;
    }

    public Optional<Reason> check(AuthorizeRequest request) {
        return blockedCategories.contains(request.merchantCategory())
                ? Optional.of(new Reason(ReasonCode.MERCHANT_CATEGORY_BLOCKED, ruleId))
                : Optional.empty();
    }
}
