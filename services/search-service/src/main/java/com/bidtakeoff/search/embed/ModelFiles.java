package com.bidtakeoff.search.embed;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;

/**
 * Downloads a model file once and proves it is the file that was expected. The address is pinned
 * to a release tag and the content to a SHA-256, so what runs is the same bytes on every machine:
 * a changed or tampered file is refused, never loaded.
 */
final class ModelFiles {

    private ModelFiles() {
    }

    /** Returns the local copy, downloading it first if it is missing or does not match the checksum. */
    static Path fetch(String url, String sha256, Path target) {
        try {
            if (Files.exists(target) && sha256.equals(sha256(target))) {
                return target;
            }
            Files.createDirectories(target.getParent());
            Path partial = target.resolveSibling(target.getFileName() + ".part");
            HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL)
                    .connectTimeout(Duration.ofSeconds(15)).build();
            HttpResponse<Path> response = http.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofMinutes(10)).build(),
                    HttpResponse.BodyHandlers.ofFile(partial));
            if (response.statusCode() != 200) {
                Files.deleteIfExists(partial);
                throw new IllegalStateException("Download of " + url + " answered HTTP " + response.statusCode());
            }
            String actual = sha256(partial);
            if (!sha256.equals(actual)) {
                Files.deleteIfExists(partial);
                throw new IllegalStateException("Checksum mismatch for " + target.getFileName() + ": expected " + sha256
                        + " but downloaded " + actual + ". The file was discarded.");
            }
            // Renamed into place only once verified, so a half-written file is never mistaken for the model.
            Files.move(partial, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            return target;
        } catch (IOException e) {
            throw new IllegalStateException("Could not fetch " + url + ": " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while fetching " + url, e);
        }
    }

    static String sha256(Path file) throws IOException {
        try (InputStream in = new DigestInputStream(Files.newInputStream(file), digest())) {
            in.transferTo(java.io.OutputStream.nullOutputStream());
            return HexFormat.of().formatHex(((DigestInputStream) in).getMessageDigest().digest());
        }
    }

    private static MessageDigest digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
