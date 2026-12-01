package com.bidtakeoff.sync.accounting;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class BackoffTest {

    @Test
    void doublesEachAttemptUpToTheCeiling() {
        assertThat(Backoff.delay(1, 500, 8000, () -> 1.0).toMillis()).isEqualTo(500);
        assertThat(Backoff.delay(2, 500, 8000, () -> 1.0).toMillis()).isEqualTo(1000);
        assertThat(Backoff.delay(4, 500, 8000, () -> 1.0).toMillis()).isEqualTo(4000);
        assertThat(Backoff.delay(9, 500, 8000, () -> 1.0).toMillis()).isEqualTo(8000);
    }

    @Test
    void jitterShavesOffUpToHalfSoClientsDoNotReturnTogether() {
        assertThat(Backoff.delay(3, 500, 8000, () -> 0.0).toMillis()).isEqualTo(1000);
        assertThat(Backoff.delay(3, 500, 8000, () -> 0.5).toMillis()).isEqualTo(1500);
    }
}
