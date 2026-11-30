package com.bidtakeoff.ingestion;

import java.nio.file.Path;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("app.ingestion")
public record IngestionProperties(Path dataDir, int minTextChars) {

    public Path uploadsDir() {
        return dataDir.resolve("uploads");
    }

    public Path pageCacheDir() {
        return dataDir.resolve("page-cache");
    }
}
