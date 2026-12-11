package io.paysentinel.money;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.LongRange;

import static org.assertj.core.api.Assertions.assertThat;

class MoneyPropertiesTest {
    @Property(tries = 1000, seed = "20261209")
    void sumAndDifferencePreserveMinorUnits(
            @ForAll @LongRange(min = 0, max = 50_000_000_000L) long left,
            @ForAll @LongRange(min = 0, max = 50_000_000_000L) long right) {
        Money total = new Money(left).plus(new Money(right));
        assertThat(total.paise()).isEqualTo(left + right);
        assertThat(total.minus(new Money(left)).paise()).isEqualTo(right);
        assertThat(total.minus(new Money(right)).paise()).isEqualTo(left);
    }

    @Property(tries = 1000, seed = "20261210")
    void feeAndNetAlwaysBalance(
            @ForAll @LongRange(min = 1, max = Money.MAX_PAISE) long gross,
            @ForAll @IntRange(min = 0, max = 10_000) int basisPoints) {
        Money amount = Money.positive(gross);
        Money fee = amount.fee(basisPoints);
        Money net = amount.minus(fee);
        assertThat(fee.paise()).isBetween(0L, gross);
        assertThat(net.plus(fee)).isEqualTo(amount);
    }
}
