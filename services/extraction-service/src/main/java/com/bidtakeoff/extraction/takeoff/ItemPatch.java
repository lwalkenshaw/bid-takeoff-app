package com.bidtakeoff.extraction.takeoff;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import com.bidtakeoff.extraction.model.ExtractedItem;

/**
 * The fields an estimator may correct, and the rules each must meet. Everything else on an item
 * (the source quote, the model's confidence) is the model's record and cannot be patched.
 */
final class ItemPatch {

    static final Set<String> FIELDS = Set.of("specSection", "description", "material", "gauge", "finish", "quantity",
            "unit", "isAlternate");

    private static final Pattern SPEC_SECTION = Pattern.compile("^\\d{2} \\d{2} \\d{2}$");

    private ItemPatch() {
    }

    /** Returns the problems with a patch; empty when it can be applied. Normalises numbers in place. */
    static List<String> validate(Map<String, Object> patch) {
        List<String> problems = new ArrayList<>();
        for (Map.Entry<String, Object> entry : new LinkedHashMap<>(patch).entrySet()) {
            String field = entry.getKey();
            Object value = entry.getValue();
            switch (field) {
                case "specSection" -> check(value instanceof String s && SPEC_SECTION.matcher(s).matches(), problems,
                        "specSection: expected a CSI MasterFormat section like \"07 41 13\"");
                case "description" -> check(value instanceof String s && s.length() >= 3 && s.length() <= 200, problems,
                        "description: expected 3 to 200 characters");
                case "material" -> check(value instanceof String s && ExtractedItem.MATERIALS.contains(s), problems,
                        "material: expected one of " + ExtractedItem.MATERIALS.stream().sorted().toList());
                case "unit" -> check(value instanceof String s && ExtractedItem.UNITS.contains(s), problems,
                        "unit: expected one of " + ExtractedItem.UNITS.stream().sorted().toList());
                case "finish" -> check(value == null || (value instanceof String s && s.length() <= 80), problems,
                        "finish: expected up to 80 characters, or null");
                case "isAlternate" -> check(value instanceof Boolean, problems, "isAlternate: expected true or false");
                case "quantity" -> {
                    boolean ok = value instanceof Number n && n.doubleValue() > 0;
                    check(ok, problems, "quantity: must be a number greater than 0");
                    if (ok) {
                        patch.put(field, ((Number) value).doubleValue());
                    }
                }
                case "gauge" -> {
                    boolean ok = value == null || (value instanceof Number n && n.doubleValue() == Math.rint(n.doubleValue())
                            && n.intValue() >= 10 && n.intValue() <= 30);
                    check(ok, problems, "gauge: expected a whole number from 10 to 30, or null");
                    if (ok && value != null) {
                        patch.put(field, ((Number) value).intValue());
                    }
                }
                default -> problems.add(field + ": this field cannot be changed");
            }
        }
        return problems;
    }

    private static void check(boolean ok, List<String> problems, String message) {
        if (!ok) {
            problems.add(message);
        }
    }
}
