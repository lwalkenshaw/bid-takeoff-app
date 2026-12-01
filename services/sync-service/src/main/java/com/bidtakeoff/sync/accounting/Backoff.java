package com.bidtakeoff.sync.accounting;

import java.time.Duration;
import java.util.function.DoubleSupplier;

/**
 * Exponential backoff with jitter: the delay doubles each attempt up to a ceiling, and a random
 * half of it is shaved off, so many clients that failed together do not all come back together.
 */
public final class Backoff {

    private Backoff() {
    }

    /** @param attempt the attempt that just failed, starting at 1 */
    public static Duration delay(int attempt, long baseDelayMs, long maxDelayMs, DoubleSupplier random) {
        double exponential = Math.min(maxDelayMs, baseDelayMs * Math.pow(2, attempt - 1));
        return Duration.ofMillis(Math.round(exponential * (0.5 + random.getAsDouble() * 0.5)));
    }
}
