package com.bidtakeoff.extraction;

import java.util.List;

import org.springframework.stereotype.Component;

import com.bidtakeoff.extraction.model.Flag;
import com.bidtakeoff.extraction.model.ItemEdit;
import com.bidtakeoff.extraction.model.RejectedItem;
import com.bidtakeoff.messaging.DocumentIngestedPayload.Page;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** JSON for the list-valued columns (flags, edits, notes, pages), which are stored as text. */
@Component
public class Json {

    private final JsonMapper mapper;

    public Json(JsonMapper mapper) {
        this.mapper = mapper;
    }

    public String write(Object value) {
        return mapper.writeValueAsString(value);
    }

    public <T> T read(byte[] body, Class<T> type) {
        return mapper.readValue(body, type);
    }

    public List<Flag> flags(String json) {
        return mapper.readValue(json, new TypeReference<List<Flag>>() { });
    }

    public List<ItemEdit> edits(String json) {
        return mapper.readValue(json, new TypeReference<List<ItemEdit>>() { });
    }

    public List<String> strings(String json) {
        return mapper.readValue(json, new TypeReference<List<String>>() { });
    }

    public List<RejectedItem> rejected(String json) {
        return mapper.readValue(json, new TypeReference<List<RejectedItem>>() { });
    }

    public List<Page> pages(String json) {
        return mapper.readValue(json, new TypeReference<List<Page>>() { });
    }
}
