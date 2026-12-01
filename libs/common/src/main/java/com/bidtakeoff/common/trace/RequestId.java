package com.bidtakeoff.common.trace;

import java.util.UUID;
import java.util.regex.Pattern;

import org.slf4j.MDC;

/**
 * One id per user action, carried from the gateway through every service and every event it
 * causes, and written on every log line along the way. Searching the logs for it shows the whole
 * story of one upload or one approval across services.
 */
public final class RequestId {

    public static final String HEADER = "X-Request-Id";
    /** The logging key; the log pattern prints it at the start of each line. */
    public static final String MDC_KEY = "requestId";

    // An id from outside is only reused if it is short and plain: it ends up in log files.
    private static final Pattern SAFE = Pattern.compile("[A-Za-z0-9._-]{1,64}");

    private RequestId() {
    }

    /** The id given, if it is safe to log; otherwise a new one. */
    public static String orNew(String candidate) {
        return candidate != null && SAFE.matcher(candidate).matches() ? candidate : UUID.randomUUID().toString();
    }

    /** The id of whatever this thread is working on, or null. */
    public static String current() {
        return MDC.get(MDC_KEY);
    }

    /** Runs the work with the id on every log line, and restores what was there before. */
    public static void with(String id, Runnable work) {
        String previous = MDC.get(MDC_KEY);
        if (id != null) {
            MDC.put(MDC_KEY, id);
        }
        try {
            work.run();
        } finally {
            if (previous == null) {
                MDC.remove(MDC_KEY);
            } else {
                MDC.put(MDC_KEY, previous);
            }
        }
    }
}
