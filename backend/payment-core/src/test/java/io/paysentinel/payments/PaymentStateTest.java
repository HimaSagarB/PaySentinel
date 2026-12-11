package io.paysentinel.payments;

import static io.paysentinel.payments.PaymentState.*;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.Test;

class PaymentStateTest {
    @Test
    void acceptsAuthorizationAndCaptureFlow() {
        assertThat(
                        CREATED.transitionTo(PROCESSING, false)
                                .transitionTo(AUTHORIZED, true)
                                .transitionTo(CAPTURE_PENDING, false)
                                .transitionTo(CAPTURED, true))
                .isEqualTo(CAPTURED);
    }

    @Test
    void timeoutPreservesUncertainty() {
        assertThat(PROCESSING.transitionTo(UNKNOWN, false)).isEqualTo(UNKNOWN);
        assertThatIllegalStateException().isThrownBy(() -> UNKNOWN.transitionTo(FAILED, false));
        assertThatIllegalStateException().isThrownBy(() -> UNKNOWN.transitionTo(PROCESSING, true));
        assertThat(UNKNOWN.transitionTo(CAPTURED, true)).isEqualTo(CAPTURED);
    }

    @Test
    void terminalStatesRejectEveryTransition() {
        for (var terminal : new PaymentState[] {CAPTURED, FAILED, CANCELLED}) {
            for (var target : values()) assertThat(terminal.canTransitionTo(target)).isFalse();
        }
    }

    @Test
    void rejectsSkippedAuthorizationAndUnconfirmedSuccess() {
        assertThatIllegalStateException().isThrownBy(() -> CREATED.transitionTo(CAPTURED, true));
        assertThatIllegalStateException()
                .isThrownBy(() -> PROCESSING.transitionTo(AUTHORIZED, false));
        assertThatIllegalStateException()
                .isThrownBy(() -> CAPTURE_PENDING.transitionTo(CAPTURED, false));
        assertThat(CREATED.canTransitionTo(null)).isFalse();
    }
}
