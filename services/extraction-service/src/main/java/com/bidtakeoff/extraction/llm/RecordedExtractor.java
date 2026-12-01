package com.bidtakeoff.extraction.llm;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;

import com.bidtakeoff.messaging.DocumentIngestedPayload.Page;

import tools.jackson.databind.json.JsonMapper;

/**
 * Record and replay around a live extractor. In replay mode no model is called, so tests, the
 * demo and CI are deterministic and free. A fixture is keyed by document hash, prompt version and
 * model, so changing the prompt or the model forces a new recording instead of a stale pass.
 */
public class RecordedExtractor implements TakeoffExtractor {

    public enum Mode { REPLAY, RECORD }

    private final Mode mode;
    private final ResourceLoader resources;
    private final String fixturesLocation;
    private final Path recordDir;
    private final String model;
    private final TakeoffExtractor live;
    private final JsonMapper json;

    /**
     * @param fixturesLocation where replay reads from, for example {@code classpath:fixtures}
     * @param recordDir        where record mode writes; fixtures found here win over the bundled ones
     * @param live             the real extractor; required in record mode, unused in replay
     */
    public RecordedExtractor(Mode mode, ResourceLoader resources, String fixturesLocation, Path recordDir, String model,
            TakeoffExtractor live, JsonMapper json) {
        if (mode == Mode.RECORD && live == null) {
            throw new IllegalArgumentException("record mode needs a live extractor");
        }
        this.mode = mode;
        this.resources = resources;
        this.fixturesLocation = fixturesLocation.replaceAll("/+$", "");
        this.recordDir = recordDir;
        this.model = model;
        this.live = live;
        this.json = json;
    }

    public static String fixtureKey(String sha256, String model) {
        return sha256.substring(0, 16) + "." + TakeoffPrompt.VERSION + "." + model.replaceAll("[^a-zA-Z0-9.-]", "_");
    }

    @Override
    public String name() {
        return mode == Mode.RECORD ? "record:" + live.name() : "replay:fixtures";
    }

    @Override
    public String model() {
        return model;
    }

    @Override
    public ExtractionResponse extract(String documentSha256, List<Page> pages) {
        String fileName = fixtureKey(documentSha256, model) + ".json";
        String recorded = read(fileName);
        if (recorded != null) {
            Object response = json.readValue(recorded, Map.class).get("response");
            return ModelJson.parse(json.writeValueAsString(response), json);
        }
        if (mode == Mode.REPLAY) {
            throw new FixtureMissingException(fileName);
        }
        ExtractionResponse response = live.extract(documentSha256, pages);
        write(fileName, documentSha256, response);
        return response;
    }

    private String read(String fileName) {
        try {
            Path recordedFile = recordDir.resolve("llm").resolve(fileName);
            if (Files.exists(recordedFile)) {
                return Files.readString(recordedFile);
            }
            Resource bundled = resources.getResource(fixturesLocation + "/llm/" + fileName);
            return bundled.exists() ? bundled.getContentAsString(StandardCharsets.UTF_8) : null;
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read the fixture " + fileName, e);
        }
    }

    private void write(String fileName, String sha256, ExtractionResponse response) {
        Map<String, Object> fixture = new LinkedHashMap<>();
        fixture.put("key", fileName.replaceFirst("\\.json$", ""));
        fixture.put("documentSha256", sha256);
        fixture.put("model", model);
        fixture.put("promptVersion", TakeoffPrompt.VERSION);
        fixture.put("recordedAt", Instant.now().toString());
        fixture.put("handWritten", false);
        fixture.put("recordedVia", "spring-ai");
        fixture.put("response", Map.of("items", response.items(), "notes", response.notes()));
        try {
            Path file = recordDir.resolve("llm").resolve(fileName);
            Files.createDirectories(file.getParent());
            Files.writeString(file, json.writerWithDefaultPrettyPrinter().writeValueAsString(fixture));
        } catch (IOException e) {
            throw new UncheckedIOException("Could not save the fixture " + fileName, e);
        }
    }
}
