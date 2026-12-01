package com.bidtakeoff.ingestion;

import java.nio.file.Path;
import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param staleAfter a document still being read after this long is taken to be orphaned by a
 *                   restart and is read again; must be longer than the slowest real ingest
 */
@ConfigurationProperties("app.ingestion")
public record IngestionProperties(Path dataDir, int minTextChars, Duration staleAfter) {

    public Path uploadsDir() {
        return dataDir.resolve("uploads");
    }

    public Path pageCacheDir() {
        return dataDir.resolve("page-cache");
    }
}
