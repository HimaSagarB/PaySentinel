package io.paysentinel.money;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class MoneyTest {
    @Test
    void calculatesFeeInIntegerPaise() {
        assertThat(Money.positive(100_000).fee(200).paise()).isEqualTo(2_000);
        assertThat(Money.positive(99).fee(200).paise()).isEqualTo(1);
        assertThat(Money.positive(Money.MAX_PAISE).fee(10_000).paise()).isEqualTo(Money.MAX_PAISE);
    }

    @ParameterizedTest
    @ValueSource(longs = {-1, 100_000_000_001L, Long.MAX_VALUE})
    void rejectsOutOfRangeAmounts(long paise) {
        assertThatIllegalArgumentException().isThrownBy(() -> new Money(paise));
    }

    @Test
    void rejectsNonpositiveTransactionAmounts() {
        assertThatIllegalArgumentException().isThrownBy(() -> Money.positive(0));
    }

    @Test
    void protectsArithmeticBounds() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new Money(Money.MAX_PAISE).plus(new Money(1)));
        assertThatIllegalArgumentException().isThrownBy(() -> new Money(1).minus(new Money(2)));
        assertThat(new Money(50).plus(new Money(25)).paise()).isEqualTo(75);
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 10001})
    void rejectsInvalidFeeRates(int rate) {
        assertThatIllegalArgumentException().isThrownBy(() -> Money.positive(100).fee(rate));
    }
}
