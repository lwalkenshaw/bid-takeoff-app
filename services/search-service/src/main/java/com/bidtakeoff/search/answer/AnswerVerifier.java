package com.bidtakeoff.search.answer;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.bidtakeoff.common.text.Grounding;
import com.bidtakeoff.search.answer.AnswerViews.VerifiedCitation;
import com.bidtakeoff.search.query.SearchViews.Hit;

/**
 * Checks a model's answer against the passages it was shown. The same rule as takeoff extraction:
 * the model proposes, code verifies. No second model judges the first.
 */
public final class AnswerVerifier {

    /** Share of a quote's words that must be found, in order, in the passage. Same bar as takeoff grounding. */
    static final double QUOTE_SUPPORT_THRESHOLD = 0.9;

    private static final Pattern NUMBER = Pattern.compile("\\d[\\d.,]*\\d|\\d");

    private AnswerVerifier() {
    }

    public record Verification(List<VerifiedCitation> citations, List<String> problems) {
    }

    public static Verification verify(AnswerResponse response, List<Hit> hits) {
        List<String> problems = new ArrayList<>();
        List<VerifiedCitation> citations = new ArrayList<>();
        for (AnswerResponse.Citation citation : response.citations()) {
            Hit cited = citation.passage() <= hits.size() ? hits.get(citation.passage() - 1) : null;
            // Prefer the passage the model named, but accept the quote from any retrieved passage:
            // the numbering is the model's bookkeeping, the quote being real is what matters.
            Hit source = cited != null && supports(cited, citation.quote()) ? cited
                    : hits.stream().filter(hit -> supports(hit, citation.quote())).findFirst().orElse(null);
            if (source == null) {
                problems.add("Quote not found in the retrieved passages: \"" + citation.quote() + "\"");
            }
            Hit shown = source != null ? source : cited != null ? cited : hits.isEmpty() ? null : hits.get(0);
            citations.add(shown == null
                    ? new VerifiedCitation(null, "", "", 0, null, "", citation.quote(), false)
                    : new VerifiedCitation(shown.passageId(), shown.documentId(), shown.filename(), shown.page(),
                            shown.section(), shown.heading(), citation.quote(), source != null));
        }
        if (response.citations().isEmpty()) {
            problems.add("The answer cites no source.");
        }
        Set<String> supported = new LinkedHashSet<>();
        citations.stream().filter(VerifiedCitation::verified).forEach(citation -> supported.addAll(numbersIn(citation.quote())));
        List<String> unsupported = numbersIn(response.answer()).stream().distinct().filter(n -> !supported.contains(n)).toList();
        if (!unsupported.isEmpty()) {
            problems.add("Number(s) in the answer not found in a verified quote: " + String.join(", ", unsupported));
        }
        return new Verification(citations, problems);
    }

    private static boolean supports(Hit hit, String quote) {
        return Grounding.quoteSupport(quote, hit.text()) >= QUOTE_SUPPORT_THRESHOLD;
    }

    static List<String> numbersIn(String text) {
        List<String> numbers = new ArrayList<>();
        Matcher matcher = NUMBER.matcher(text == null ? "" : text);
        while (matcher.find()) {
            numbers.add(matcher.group().replace(",", ""));
        }
        return numbers;
    }
}
