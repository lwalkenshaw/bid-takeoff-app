package com.bidtakeoff.ingestion.pdf;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.springframework.stereotype.Component;

/** Runs poppler and tesseract. Arguments are passed as a list, never through a shell. */
@Component
public class CommandRunner {

    private final Duration timeout;

    public CommandRunner() {
        this(Duration.ofSeconds(120));
    }

    public CommandRunner(Duration timeout) {
        this.timeout = timeout;
    }

    /** Runs the command and returns what it printed. Fails on a non-zero exit or a timeout. */
    public String run(List<String> command) {
        Process process;
        try {
            process = new ProcessBuilder(command).redirectErrorStream(true).start();
        } catch (IOException e) {
            // On Linux a missing binary surfaces as an IOException from start().
            throw new ToolMissingException(command.get(0));
        }
        // The output is drained on another thread. Reading it here would block until the process
        // closes its output, which a hung process never does, and the timeout below would never
        // be reached. Not reading it at all would block the process once the pipe is full.
        CompletableFuture<byte[]> output = CompletableFuture.supplyAsync(() -> readAll(process.getInputStream()));
        try {
            if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                kill(process);
                throw new IllegalStateException(command.get(0) + " did not finish within " + timeout.toSeconds() + "s and was stopped");
            }
            String text = new String(output.get(10, TimeUnit.SECONDS), StandardCharsets.UTF_8);
            if (process.exitValue() != 0) {
                throw new IllegalStateException(command.get(0) + " failed (" + process.exitValue() + "): " + text.strip());
            }
            return text;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            kill(process);
            throw new IllegalStateException(command.get(0) + " was interrupted", e);
        } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException e) {
            kill(process);
            throw new IllegalStateException("Could not read the output of " + command.get(0), e);
        }
    }

    /** Stops the process and anything it started, so a hung tool does not outlive its request. */
    private static void kill(Process process) {
        process.descendants().forEach(ProcessHandle::destroyForcibly);
        process.destroyForcibly();
    }

    private static byte[] readAll(InputStream in) {
        try (in) {
            return in.readAllBytes();
        } catch (IOException e) {
            return new byte[0]; // the stream closes under us when the process is killed
        }
    }
}
