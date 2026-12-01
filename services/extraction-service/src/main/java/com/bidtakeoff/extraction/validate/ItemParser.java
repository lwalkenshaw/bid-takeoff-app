package com.bidtakeoff.extraction.validate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import com.bidtakeoff.extraction.model.ExtractedItem;

/**
 * Checks one raw item from the model against the schema it was asked to follow. Done by hand,
 * item by item, so one malformed item is rejected with its reasons and the rest survive.
 */
final class ItemParser {

    private static final Pattern SPEC_SECTION = Pattern.compile("^\\d{2} \\d{2} \\d{2}$");

    record Parsed(ExtractedItem item, List<String> problems) {

        boolean ok() {
            return problems.isEmpty();
        }
    }

    private final List<String> problems = new ArrayList<>();
    private final Map<?, ?> raw;

    private ItemParser(Map<?, ?> raw) {
        this.raw = raw;
    }

    static Parsed parse(Object raw) {
        if (!(raw instanceof Map<?, ?> map)) {
            return new Parsed(null, List.of("item: expected an object"));
        }
        return new ItemParser(map).parse();
    }

    private Parsed parse() {
        String itemRef = optionalString("itemRef", 0, 60);
        String specSection = string("specSection", 1, 20);
        if (specSection != null && !SPEC_SECTION.matcher(specSection).matches()) {
            problems.add("specSection: expected a CSI MasterFormat section like \"07 41 13\"");
        }
        String description = string("description", 3, 200);
        String material = oneOf("material", ExtractedItem.MATERIALS);
        Integer gauge = null;
        if (raw.get("gauge") != null) {
            Double value = number("gauge");
            if (value != null && (value != Math.rint(value) || value < 10 || value > 30)) {
                problems.add("gauge: expected a whole number from 10 to 30, or null");
            } else if (value != null) {
                gauge = value.intValue();
            }
        }
        String finish = optionalString("finish", 0, 80);
        Double quantity = number("quantity");
        if (quantity != null && quantity <= 0) {
            problems.add("quantity: must be greater than 0");
        }
        String unit = oneOf("unit", ExtractedItem.UNITS);
        Boolean isAlternate = raw.get("isAlternate") instanceof Boolean b ? b : null;
        if (isAlternate == null) {
            problems.add("isAlternate: expected true or false");
        }
        Double confidence = number("modelConfidence");
        if (confidence != null && (confidence < 0 || confidence > 1)) {
            problems.add("modelConfidence: expected a number from 0 to 1");
        }

        Integer page = null;
        String quote = null;
        if (raw.get("source") instanceof Map<?, ?> source) {
            if (source.get("page") instanceof Number n && n.doubleValue() == Math.rint(n.doubleValue()) && n.intValue() >= 1) {
                page = n.intValue();
            } else {
                problems.add("source.page: expected a page number, 1 or higher");
            }
            if (source.get("quote") instanceof String s && s.length() >= 3 && s.length() <= 400) {
                quote = s;
            } else {
                problems.add("source.quote: expected 3 to 400 characters copied from the page");
            }
        } else {
            problems.add("source: expected an object with page and quote");
        }

        if (!problems.isEmpty()) {
            return new Parsed(null, List.copyOf(problems));
        }
        return new Parsed(new ExtractedItem(itemRef, specSection, description, material, gauge, finish, quantity, unit,
                isAlternate, page, quote, confidence), List.of());
    }

    private String string(String field, int min, int max) {
        if (!(raw.get(field) instanceof String value)) {
            problems.add(field + ": expected text");
            return null;
        }
        if (value.length() < min || value.length() > max) {
            problems.add(field + ": expected " + min + " to " + max + " characters");
            return null;
        }
        return value;
    }

    private String optionalString(String field, int min, int max) {
        return raw.get(field) == null ? null : string(field, min, max);
    }

    private String oneOf(String field, java.util.Set<String> allowed) {
        if (raw.get(field) instanceof String value && allowed.contains(value)) {
            return value;
        }
        problems.add(field + ": expected one of " + allowed.stream().sorted().toList());
        return null;
    }

    private Double number(String field) {
        if (raw.get(field) instanceof Number value) {
            return value.doubleValue();
        }
        problems.add(field + ": expected a number");
        return null;
    }
}
