package com.dhanprahari.limits.ml;

import com.dhanprahari.common.Channel;
import com.dhanprahari.common.dto.AuthorizeRequest;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Set;

/**
 * Builds the model input exactly as risk-model/features.py does (contracts/features.yaml order). Uses only the
 * request and counter values already returned by the single Aerospike operate(): zero extra I/O.
 * Parity with Python is enforced by FeatureParityTest against contracts/feature-fixtures.json.
 */
public class FeatureBuilder {

    public static final int FEATURE_COUNT = 11;

    private final Set<String> highRiskMccs;
    private final ZoneId zone;

    public FeatureBuilder(Set<String> highRiskMccs, ZoneId zone) {
        this.highRiskMccs = Set.copyOf(highRiskMccs);
        this.zone = zone;
    }

    public double[] build(AuthorizeRequest request, long velocity10m, long dailySpentPaise, Instant now) {
        return build(request.amountPaise(), velocity10m, dailySpentPaise, now.atZone(zone).getHour(),
                request.channel(), request.merchantCategory());
    }

    double[] build(long amountPaise, long velocity10m, long dailySpentPaise, int hourIst, Channel channel, String mcc) {
        double amountRupees = amountPaise / 100.0;
        double dailyRupees = dailySpentPaise / 100.0;
        return new double[] {
                Math.log1p(amountRupees),
                velocity10m,
                Math.log1p(dailyRupees),
                amountPaise / (double) (dailySpentPaise + amountPaise),
                hourIst,
                hourIst <= 5 ? 1.0 : 0.0,
                channel == Channel.UPI ? 1.0 : 0.0,
                channel == Channel.WALLET ? 1.0 : 0.0,
                channel == Channel.AEPS ? 1.0 : 0.0,
                channel == Channel.BILL ? 1.0 : 0.0,
                highRiskMccs.contains(mcc) ? 1.0 : 0.0,
        };
    }
}
