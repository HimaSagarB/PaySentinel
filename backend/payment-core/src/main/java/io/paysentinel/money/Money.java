package io.paysentinel.money;

/** INR minor units only. The cap bounds operations and aggregate arithmetic. */
public record Money(long paise) {
    public static final long MAX_PAISE = 100_000_000_000L; // INR 1 billion, synthetic limit

    public Money {
        if (paise < 0 || paise > MAX_PAISE) {
            throw new IllegalArgumentException(
                    "Amount must be between 0 and " + MAX_PAISE + " paise");
        }
    }

    public static Money positive(long paise) {
        if (paise <= 0) throw new IllegalArgumentException("Amount must be positive");
        return new Money(paise);
    }

    public Money plus(Money other) {
        return new Money(Math.addExact(paise, other.paise));
    }

    public Money minus(Money other) {
        return new Money(Math.subtractExact(paise, other.paise));
    }

    /** Floor to paise, 0..10000 basis points. No floating point or intermediate overflow. */
    public Money fee(int basisPoints) {
        if (basisPoints < 0 || basisPoints > 10_000) {
            throw new IllegalArgumentException("Fee must be between 0 and 10000 basis points");
        }
        return new Money(Math.multiplyExact(paise, basisPoints) / 10_000);
    }
}
