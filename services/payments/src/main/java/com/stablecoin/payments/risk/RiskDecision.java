package com.stablecoin.payments.risk;

import java.util.List;

/**
 * Risk's answer for one payout.
 *
 * @param score model anomaly score from 0 to 1000
 * @param modelVersion empty while the model runs in shadow mode
 */
public record RiskDecision(
        Outcome outcome, int score, List<String> reasons, String rulesVersion, String modelVersion) {

    public enum Outcome {
        ALLOW,
        DENY,
        /** Goes to the manual review queue. */
        REVIEW
    }

    public RiskDecision {
        reasons = List.copyOf(reasons);
    }
}
