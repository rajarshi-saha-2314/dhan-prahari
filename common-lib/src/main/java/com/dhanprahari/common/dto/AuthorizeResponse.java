package com.dhanprahari.common.dto;

import com.dhanprahari.common.Decision;
import com.dhanprahari.common.Reason;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Response body of {@code POST /authorize}. DENY is a business decision and is returned with HTTP 200.
 *
 * @param reasons   empty for ALLOW
 * @param riskScore ML fraud score in [0, 1]; null until the model is introduced in Phase 6
 * @param decidedAt decision time in IST, the zone that daily/monthly windows are computed in
 */
public record AuthorizeResponse(
        String txnId,
        Decision decision,
        List<Reason> reasons,
        Double riskScore,
        OffsetDateTime decidedAt) {

    public AuthorizeResponse {
        reasons = List.copyOf(reasons);
    }
}
