package com.dhanprahari.common.events;

import com.dhanprahari.common.Channel;
import com.dhanprahari.common.Decision;
import com.dhanprahari.common.Reason;
import java.time.Instant;
import java.util.List;

/**
 * Published to {@code txn.decisions} after every authorize (JSON, key = accountId).
 * {@code decidedAt} lets consumers recompute the day/month windows the transaction was counted in.
 */
public record DecisionEvent(
        String eventId,
        String txnId,
        String accountId,
        long amountPaise,
        Channel channel,
        String merchantId,
        String merchantCategory,
        Decision decision,
        List<Reason> reasons,
        Double riskScore,
        Instant decidedAt) {
}
