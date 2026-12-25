package com.stablecoin.payments.risk;

/**
 * Risk did not give a usable answer: it is down, too slow, or replied with no
 * decision. Payments fails closed: the payout stays where it is and nothing
 * is held or approved until a retry gets a real decision.
 */
public class RiskUnavailableException extends RuntimeException {

    public RiskUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
