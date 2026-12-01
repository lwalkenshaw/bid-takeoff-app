package com.bidtakeoff.ingestion.pdf;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

class CommandRunnerTest {

    @Test
    void returnsWhatTheCommandPrinted() {
        assertThat(new CommandRunner().run(List.of("echo", "12,450 SF"))).isEqualTo("12,450 SF\n");
    }

    @Test
    void readsOutputLargerThanAPipeBufferWithoutBlocking() {
        String output = new CommandRunner().run(List.of("sh", "-c", "head -c 300000 /dev/zero | tr '\\0' x"));

        assertThat(output).hasSize(300000);
    }

    @Test
    @Timeout(10)
    void stopsACommandThatHangsInsteadOfWaitingForItForever() {
        CommandRunner impatient = new CommandRunner(Duration.ofMillis(500));

        // sleep prints nothing and keeps its output open: reading first would never reach the timeout.
        assertThatThrownBy(() -> impatient.run(List.of("sleep", "60")))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("did not finish within");
    }

    @Test
    @Timeout(10)
    void stopsWhatTheCommandStartedToo() {
        CommandRunner impatient = new CommandRunner(Duration.ofMillis(500));

        assertThatThrownBy(() -> impatient.run(List.of("sh", "-c", "sleep 60; echo done")))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("did not finish within");
    }

    @Test
    void reportsANonZeroExitWithTheOutput() {
        assertThatThrownBy(() -> new CommandRunner().run(List.of("sh", "-c", "echo bad input; exit 3")))
                .isInstanceOf(IllegalStateException.class).hasMessage("sh failed (3): bad input");
    }

    @Test
    void saysWhichToolIsMissing() {
        assertThatThrownBy(() -> new CommandRunner().run(List.of("no-such-tool-here"))).isInstanceOf(ToolMissingException.class);
    }
}
