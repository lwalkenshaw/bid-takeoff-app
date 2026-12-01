package com.bidtakeoff.search.answer;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.bidtakeoff.search.answer.AnswerResponse.Citation;
import com.bidtakeoff.search.query.SearchViews.Hit;
import com.bidtakeoff.search.query.SearchViews.Retrieval;

class AnswerVerifierTest {

    private static final List<Hit> HITS = List.of(
            hit(1, "1.4 WARRANTY. Manufacturer's 20 year finish warranty and installer's 2 year workmanship warranty."),
            hit(2, "2.1 STANDING SEAM ROOF PANELS. 24 gauge Galvalume coated steel, 16 in. wide panels"));

    private static Hit hit(int page, String text) {
        return new Hit("doc:" + page + ":0", "doc", "roof.pdf", page, "07 41 13", text.substring(0, 12), text, 0, text.length(),
                1.0, List.of(), new Retrieval(1, null, null));
    }

    private static AnswerResponse answer(String text, Citation... citations) {
        return new AnswerResponse(true, text, List.of(citations));
    }

    @Test
    void acceptsAnAnswerWhoseQuoteAndNumbersAreInAPassage() {
        AnswerVerifier.Verification result = AnswerVerifier.verify(
                answer("The finish warranty is 20 years.", new Citation(1, "Manufacturer's 20 year finish warranty")), HITS);

        assertThat(result.problems()).isEmpty();
        assertThat(result.citations()).hasSize(1);
        assertThat(result.citations().get(0).verified()).isTrue();
        assertThat(result.citations().get(0).page()).isEqualTo(1);
    }

    @Test
    void catchesANumberTheQuoteDoesNotSupport() {
        // The seeded mistake: a real quote, but the answer says 25 where the document says 20.
        AnswerVerifier.Verification result = AnswerVerifier.verify(
                answer("The finish warranty is 25 years.", new Citation(1, "Manufacturer's 20 year finish warranty")), HITS);

        assertThat(result.problems()).containsExactly("Number(s) in the answer not found in a verified quote: 25");
    }

    @Test
    void catchesAQuoteThatIsNotInAnyRetrievedPassage() {
        AnswerVerifier.Verification result = AnswerVerifier.verify(answer("The roof panels carry a Class A fire rating.",
                new Citation(1, "Roof panels shall be a Class A fire rated assembly")), HITS);

        assertThat(result.problems()).hasSize(1);
        assertThat(result.problems().get(0)).startsWith("Quote not found in the retrieved passages");
        assertThat(result.citations().get(0).verified()).isFalse();
    }

    @Test
    void acceptsARealQuoteEvenWhenTheModelNamedTheWrongPassage() {
        AnswerVerifier.Verification result = AnswerVerifier.verify(
                answer("The panels are 24 gauge.", new Citation(1, "24 gauge Galvalume coated steel")), HITS);

        assertThat(result.problems()).isEmpty();
        assertThat(result.citations().get(0).page()).isEqualTo(2);
    }

    @Test
    void anAnswerWithNoCitationIsNeverVerified() {
        assertThat(AnswerVerifier.verify(answer("It is fine."), HITS).problems()).containsExactly("The answer cites no source.");
    }

    @Test
    void aPassageNumberThatDoesNotExistIsHandled() {
        AnswerVerifier.Verification result = AnswerVerifier.verify(
                answer("Yes.", new Citation(9, "this text is nowhere at all")), HITS);

        assertThat(result.citations().get(0).verified()).isFalse();
        assertThat(result.problems()).hasSize(1);
    }

    @Test
    void readsNumbersTheWayTheyArePrinted() {
        assertThat(AnswerVerifier.numbersIn("12,450 SF at 0.063 in. and 24 ga")).containsExactly("12450", "0.063", "24");
    }
}
