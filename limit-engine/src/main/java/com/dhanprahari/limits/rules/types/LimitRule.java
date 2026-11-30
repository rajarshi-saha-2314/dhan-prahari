package com.dhanprahari.limits.rules.types;

import com.dhanprahari.common.dto.AuthorizeRequest;

/**
 * Strategy interface for limit rules. Two families:
 * <ul>
 *   <li>{@link CounterRule}: needs a counter (amount per day/month, velocity), enforced atomically in Aerospike.</li>
 *   <li>{@link MerchantCategoryRule}: decided from the request alone, in memory, before any I/O.</li>
 * </ul>
 * Sealed so the evaluator handles every rule type explicitly; a new type is a compile error until handled.
 */
public sealed interface LimitRule permits CounterRule, MerchantCategoryRule {

    String ruleId();

    /** Whether this rule applies to the request at all (e.g. a UPI-only rule ignores AEPS transactions). */
    boolean appliesTo(AuthorizeRequest request);
}
