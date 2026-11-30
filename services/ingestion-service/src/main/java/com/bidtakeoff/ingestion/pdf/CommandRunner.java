package com.bidtakeoff.ingestion.pdf;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.springframework.stereotype.Component;

/** Runs poppler and tesseract. Arguments are passed as a list, never through a shell. */
@Component
public class CommandRunner {

    private static final long TIMEOUT_SECONDS = 120;

    /** Runs the command and returns what it printed. Fails on a non-zero exit or a timeout. */
    public String run(List<String> command) {
        Process process;
        try {
            process = new ProcessBuilder(command).redirectErrorStream(true).start();
        } catch (IOException e) {
            // On Linux a missing binary surfaces as an IOException from start().
            throw new ToolMissingException(command.get(0));
        }
        try {
            // Read before waiting: a full pipe would otherwise block the child forever.
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new IllegalStateException(command.get(0) + " did not finish within " + TIMEOUT_SECONDS + "s");
            }
            if (process.exitValue() != 0) {
                throw new IllegalStateException(command.get(0) + " failed (" + process.exitValue() + "): " + output.strip());
            }
            return output;
        } catch (IOException e) {
            throw new IllegalStateException("Could not read the output of " + command.get(0), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
            throw new IllegalStateException(command.get(0) + " was interrupted", e);
        }
    }
}
