package com.haulbox.fleet.domain;

/**
 * Strictly ordered OS&D Claims Saga stages.
 * Monotonic stage ranks prevent out-of-order Kafka events from regressing state.
 */
public enum OsdClaimStage {
    INTAKE(1),
    HUB_ATTRIBUTION(2),
    LIABILITY_RESOLVED(3),
    REFUND_DISPATCHED(4),
    REPLACEMENT_DISPATCHED(4),
    COMPENSATED(5);

    private final int rank;

    OsdClaimStage(int rank) {
        this.rank = rank;
    }

    public int rank() {
        return rank;
    }

    public boolean canTransitionTo(OsdClaimStage target) {
        if (target == COMPENSATED) {
            return this != COMPENSATED;
        }
        return target.rank == this.rank + 1;
    }
}
