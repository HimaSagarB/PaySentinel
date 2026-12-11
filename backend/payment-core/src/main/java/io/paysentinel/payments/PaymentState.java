package io.paysentinel.payments;

import java.util.Set;

public enum PaymentState {
    CREATED,
    PROCESSING,
    AUTHORIZED,
    CAPTURE_PENDING,
    CAPTURED,
    FAILED,
    UNKNOWN,
    CANCELLED;

    public boolean canTransitionTo(PaymentState target) {
        if (target == null) return false;
        return switch (this) {
            case CREATED -> Set.of(PROCESSING, CANCELLED).contains(target);
            case PROCESSING -> Set.of(AUTHORIZED, FAILED, UNKNOWN).contains(target);
            case AUTHORIZED -> target == CAPTURE_PENDING;
            case CAPTURE_PENDING -> Set.of(CAPTURED, FAILED, UNKNOWN).contains(target);
            case UNKNOWN -> Set.of(AUTHORIZED, CAPTURED, FAILED).contains(target);
            case CAPTURED, FAILED, CANCELLED -> false;
        };
    }

    public PaymentState transitionTo(PaymentState target, boolean definitiveProviderEvidence) {
        if (!canTransitionTo(target)) {
            throw new IllegalStateException(
                    "Invalid payment transition: " + this + " -> " + target);
        }
        if ((this == UNKNOWN || target == FAILED || target == AUTHORIZED || target == CAPTURED)
                && !definitiveProviderEvidence) {
            throw new IllegalStateException("Transition requires definitive provider evidence");
        }
        return target;
    }
}
