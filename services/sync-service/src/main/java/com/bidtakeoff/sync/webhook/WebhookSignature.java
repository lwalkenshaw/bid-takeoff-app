package com.bidtakeoff.sync.webhook;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Signature format: "t=<unix seconds>,v1=<hex hmac-sha256 of t.rawBody>". Signing the timestamp
 * with the body stops anyone replaying an old, validly signed event.
 */
public final class WebhookSignature {

    public static final String HEADER = "X-Accounting-Signature";

    private WebhookSignature() {
    }

    public static String sign(String secret, String rawBody, long timestampSeconds) {
        return "t=" + timestampSeconds + ",v1=" + HexFormat.of().formatHex(hmac(secret, timestampSeconds + "." + rawBody));
    }

    /** Returns null when the signature is good, otherwise why it was refused. */
    public static String problem(String secret, String header, String rawBody, Instant now, long toleranceSeconds) {
        if (header == null || header.isBlank()) {
            return "missing signature header";
        }
        Map<String, String> parts = new HashMap<>();
        for (String pair : header.split(",")) {
            int equals = pair.indexOf('=');
            if (equals > 0) {
                parts.put(pair.substring(0, equals).trim(), pair.substring(equals + 1).trim());
            }
        }
        long timestamp;
        try {
            timestamp = Long.parseLong(parts.getOrDefault("t", ""));
        } catch (NumberFormatException e) {
            return "malformed signature header";
        }
        if (!parts.containsKey("v1")) {
            return "malformed signature header";
        }
        if (Math.abs(now.getEpochSecond() - timestamp) > toleranceSeconds) {
            return "timestamp outside tolerance";
        }
        byte[] given;
        try {
            given = HexFormat.of().parseHex(parts.get("v1"));
        } catch (IllegalArgumentException e) {
            return "malformed signature";
        }
        // Constant-time comparison: how long it takes must not reveal how many bytes matched.
        return MessageDigest.isEqual(given, hmac(secret, timestamp + "." + rawBody)) ? null : "signature mismatch";
    }

    private static byte[] hmac(String secret, String message) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return mac.doFinal(message.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
