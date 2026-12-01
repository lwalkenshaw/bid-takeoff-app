package com.bidtakeoff.search.answer;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;

import com.bidtakeoff.common.text.Grounding;
import com.bidtakeoff.search.query.SearchViews.Hit;

import tools.jackson.databind.json.JsonMapper;

/**
 * Record and replay for answers. The key is the question, the documents searched, the prompt
 * version and the model. It deliberately leaves out which passages were retrieved: a replayed
 * answer is still checked against the passages retrieved now, so if retrieval has changed and the
 * quote is no longer among them, the answer comes back unverified instead of silently passing.
 */
public class RecordedAnswerModel implements AnswerModel {

    public enum Mode { REPLAY, RECORD }

    private final Mode mode;
    private final ResourceLoader resources;
    private final String fixturesLocation;
    private final Path recordDir;
    private final String model;
    private final AnswerModel live;
    private final JsonMapper json;

    public RecordedAnswerModel(Mode mode, ResourceLoader resources, String fixturesLocation, Path recordDir, String model,
            AnswerModel live, JsonMapper json) {
        if (mode == Mode.RECORD && live == null) {
            throw new IllegalArgumentException("record mode needs a live model");
        }
        this.mode = mode;
        this.resources = resources;
        this.fixturesLocation = fixturesLocation.replaceAll("/+$", "");
        this.recordDir = recordDir;
        this.model = model;
        this.live = live;
        this.json = json;
    }

    public static String fixtureKey(String question, List<String> scope, String model) {
        String material = Grounding.normalize(question) + "\n" + String.join(",", scope.stream().sorted().toList());
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(material.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash).substring(0, 16) + "." + AnswerPrompt.VERSION + "."
                    + model.replaceAll("[^a-zA-Z0-9.-]", "_");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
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
    public AnswerResponse answer(String question, List<String> scope, List<Hit> hits) {
        String fileName = fixtureKey(question, scope, model) + ".json";
        String recorded = read(fileName);
        if (recorded != null) {
            if (!(json.readValue(recorded, Map.class).get("response") instanceof Map<?, ?> response)) {
                throw new IllegalStateException("The fixture " + fileName + " has no response");
            }
            return AnswerJson.fromMap(response);
        }
        if (mode == Mode.REPLAY) {
            throw new FixtureMissingException(fileName);
        }
        AnswerResponse response = live.answer(question, scope, hits);
        write(fileName, question, scope, hits, response);
        return response;
    }

    private String read(String fileName) {
        try {
            Path recordedFile = recordDir.resolve("llm").resolve("answers").resolve(fileName);
            if (Files.exists(recordedFile)) {
                return Files.readString(recordedFile);
            }
            Resource bundled = resources.getResource(fixturesLocation + "/llm/answers/" + fileName);
            return bundled.exists() ? bundled.getContentAsString(StandardCharsets.UTF_8) : null;
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read the fixture " + fileName, e);
        }
    }

    private void write(String fileName, String question, List<String> scope, List<Hit> hits, AnswerResponse response) {
        Map<String, Object> fixture = new LinkedHashMap<>();
        fixture.put("key", fileName.replaceFirst("\\.json$", ""));
        fixture.put("question", question);
        fixture.put("scope", scope.stream().sorted().toList());
        fixture.put("model", model);
        fixture.put("promptVersion", AnswerPrompt.VERSION);
        fixture.put("recordedAt", Instant.now().toString());
        fixture.put("passagesShown", AnswerPrompt.describe(hits));
        fixture.put("handWritten", false);
        fixture.put("recordedVia", "spring-ai");
        fixture.put("response", response);
        try {
            Path file = recordDir.resolve("llm").resolve("answers").resolve(fileName);
            Files.createDirectories(file.getParent());
            Files.writeString(file, json.writerWithDefaultPrettyPrinter().writeValueAsString(fixture));
        } catch (IOException e) {
            throw new UncheckedIOException("Could not save the fixture " + fileName, e);
        }
    }
}
