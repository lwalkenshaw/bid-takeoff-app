package com.bidtakeoff.extraction.validate;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.bidtakeoff.extraction.model.ExtractedItem;
import com.bidtakeoff.extraction.model.Flag;
import com.bidtakeoff.extraction.model.FlagCode;
import com.bidtakeoff.extraction.model.ItemStatus;
import com.bidtakeoff.messaging.DocumentIngestedPayload.Page;

class TakeoffValidatorTest {

    private static final List<Page> PAGES = List.of(
            new Page(1, String.join("\n",
                    " R-1   07 41 13   Standing seam roof panels   Galvalume steel   24   PVDF   12,450   SF",
                    " R-2   07 41 13   Panel ridge cap             Galvalume steel   24   PVDF   310      LF",
                    " ALT-2 07 72 53   Snow guards, Alternate No. 2                Aluminum      85       EA"),
                    "TEXT", null, null),
            new Page(2, "W-1 07 42 13 Insulated panels 22 8.200 SF", "OCR", 62.0, 55.0));

    /** A clean, grounded item; each test changes only what it is about. */
    private static Map<String, Object> item(Map<String, Object> overrides) {
        Map<String, Object> item = new HashMap<>();
        item.put("itemRef", "R-1");
        item.put("specSection", "07 41 13");
        item.put("description", "Standing seam roof panels");
        item.put("material", "galvalume_steel");
        item.put("gauge", 24);
        item.put("finish", "PVDF");
        item.put("quantity", 12450);
        item.put("unit", "SF");
        item.put("isAlternate", false);
        item.put("source", Map.of("page", 1, "quote", "R-1 07 41 13 Standing seam roof panels Galvalume steel 24 PVDF 12,450 SF"));
        item.put("modelConfidence", 0.95);
        item.putAll(overrides);
        return item;
    }

    private static TakeoffValidator.Result run(Object... items) {
        return TakeoffValidator.validate(List.of(items), PAGES, TakeoffValidator.Options.defaults(), "doc");
    }

    private static List<FlagCode> codes(TakeoffValidator.ValidatedItem item) {
        return item.flags().stream().map(Flag::code).toList();
    }

    @Test
    void passesACleanGroundedItemStraightToReady() {
        TakeoffValidator.Result result = run(item(Map.of()));

        assertThat(result.rejected()).isEmpty();
        assertThat(result.items()).hasSize(1);
        assertThat(result.items().get(0).flags()).isEmpty();
        assertThat(result.items().get(0).status()).isEqualTo(ItemStatus.READY);
        assertThat(result.items().get(0).id()).isEqualTo("doc-i1");
    }

    @Test
    void rejectsSchemaFailuresItemByItemWithoutLosingTheRest() {
        TakeoffValidator.Result result = run(item(Map.of()), item(Map.of("specSection", "074113", "quantity", "lots")), "not an object");

        assertThat(result.items()).hasSize(1);
        assertThat(result.rejected()).hasSize(2);
        assertThat(String.join(" ", result.rejected().get(0).reasons())).contains("specSection").contains("quantity");
        assertThat(result.rejected().get(1).reasons()).containsExactly("item: expected an object");
    }

    @Test
    void rejectsReferencesToPagesThatDoNotExist() {
        TakeoffValidator.Result result = run(item(Map.of("source", Map.of("page", 9, "quote", "anything at all"))));

        assertThat(result.rejected().get(0).reasons().get(0)).contains("page 9 does not exist");
    }

    @Test
    void blocksAHallucinatedItem() {
        TakeoffValidator.ValidatedItem item = run(item(Map.of("description", "Box gutters", "quantity", 280, "unit", "LF",
                "source", Map.of("page", 1, "quote", "Box gutters 6 in. 280 LF")))).items().get(0);

        assertThat(codes(item)).contains(FlagCode.UNGROUNDED);
        assertThat(item.flags().stream().filter(f -> f.code() == FlagCode.UNGROUNDED).findFirst().orElseThrow().blocking()).isTrue();
        assertThat(item.status()).isEqualTo(ItemStatus.NEEDS_REVIEW);
    }

    @Test
    void blocksANumberTakenFromTheWrongColumnTheGaugeNotTheQuantity() {
        TakeoffValidator.ValidatedItem item = run(item(Map.of("quantity", 24, "unit", "SF"))).items().get(0);

        assertThat(codes(item)).containsExactly(FlagCode.UNIT_NOT_IN_SOURCE);
        assertThat(item.flags().get(0).blocking()).isTrue();
        assertThat(item.flags().get(0).message()).contains("gauge");
    }

    @Test
    void blocksAQuantityWithTheWrongUnit() {
        TakeoffValidator.ValidatedItem item = run(item(Map.of("unit", "LF"))).items().get(0);

        assertThat(codes(item)).containsExactly(FlagCode.UNIT_NOT_IN_SOURCE);
        assertThat(item.flags().get(0).message()).isEqualTo("The quote shows 12450 SF, not 12450 LF.");
    }

    @Test
    void blocksAQuantityTheModelChanged() {
        TakeoffValidator.ValidatedItem item = run(item(Map.of("itemRef", "R-2", "description", "Panel ridge cap", "quantity", 3100,
                "unit", "LF", "source", Map.of("page", 1, "quote", "R-2 07 41 13 Panel ridge cap Galvalume steel 24 PVDF 310 LF")))).items().get(0);

        assertThat(codes(item)).containsExactly(FlagCode.QTY_NOT_IN_SOURCE);
    }

    @Test
    void marksAlternatesTheModelMissedFromTheSourceText() {
        Map<String, Object> overrides = new HashMap<>(Map.of("itemRef", "ALT-2", "specSection", "07 72 53", "description", "Snow guards",
                "material", "aluminum", "quantity", 85, "unit", "EA",
                "source", Map.of("page", 1, "quote", "ALT-2 07 72 53 Snow guards, Alternate No. 2 Aluminum 85 EA")));
        overrides.put("gauge", null);

        TakeoffValidator.ValidatedItem item = run(item(overrides)).items().get(0);

        assertThat(item.item().isAlternate()).isTrue();
        assertThat(codes(item)).containsExactly(FlagCode.ALTERNATE);
    }

    @Test
    void flagsScannedPagesAndUnsureModelsWithoutBlocking() {
        TakeoffValidator.ValidatedItem item = run(item(Map.of("itemRef", "W-1", "specSection", "07 42 13", "description", "Insulated panels",
                "material", "galvanized_steel", "gauge", 22, "quantity", 8200,
                "source", Map.of("page", 2, "quote", "W-1 07 42 13 Insulated panels 22 8.200 SF"), "modelConfidence", 0.6))).items().get(0);

        assertThat(codes(item)).containsExactly(FlagCode.QTY_OCR_AMBIGUOUS, FlagCode.LOW_OCR_CONFIDENCE, FlagCode.LOW_MODEL_CONFIDENCE);
        assertThat(item.flags()).noneMatch(Flag::blocking);
        assertThat(item.status()).isEqualTo(ItemStatus.NEEDS_REVIEW);
    }

    @Test
    void flagsDuplicates() {
        TakeoffValidator.Result result = run(item(Map.of()), item(Map.of()));

        assertThat(codes(result.items().get(1))).containsExactly(FlagCode.POSSIBLE_DUPLICATE);
        assertThat(result.items().get(1).flags().get(0).message()).isEqualTo("Matches item R-1.");
    }

    @Test
    void anEditedItemIsCheckedAgainAndOnlyARealCorrectionClearsTheBlock() {
        TakeoffValidator.ValidatedItem wrong = run(item(Map.of("itemRef", "R-2", "description", "Panel ridge cap", "quantity", 3100,
                "unit", "LF", "source", Map.of("page", 1, "quote", "R-2 07 41 13 Panel ridge cap Galvalume steel 24 PVDF 310 LF")))).items().get(0);
        assertThat(codes(wrong)).containsExactly(FlagCode.QTY_NOT_IN_SOURCE);
        ExtractedItem it = wrong.item();

        ExtractedItem otherField = new ExtractedItem(it.itemRef(), it.specSection(), it.description(), it.material(), it.gauge(), "Matte",
                it.quantity(), it.unit(), it.isAlternate(), it.sourcePage(), it.sourceQuote(), it.modelConfidence());
        assertThat(TakeoffValidator.recheck(otherField, PAGES.get(0), TakeoffValidator.Options.defaults(), wrong.flags()))
                .extracting(Flag::code).containsExactly(FlagCode.QTY_NOT_IN_SOURCE);

        ExtractedItem corrected = new ExtractedItem(it.itemRef(), it.specSection(), it.description(), it.material(), it.gauge(), it.finish(),
                310, it.unit(), it.isAlternate(), it.sourcePage(), it.sourceQuote(), it.modelConfidence());
        assertThat(TakeoffValidator.recheck(corrected, PAGES.get(0), TakeoffValidator.Options.defaults(), wrong.flags())).isEmpty();

        ExtractedItem wrongUnit = new ExtractedItem(it.itemRef(), it.specSection(), it.description(), it.material(), it.gauge(), it.finish(),
                310, "SF", it.isAlternate(), it.sourcePage(), it.sourceQuote(), it.modelConfidence());
        assertThat(TakeoffValidator.recheck(wrongUnit, PAGES.get(0), TakeoffValidator.Options.defaults(), wrong.flags()))
                .extracting(Flag::code).containsExactly(FlagCode.UNIT_NOT_IN_SOURCE);
    }

    @Test
    void recheckingKeepsTheAlternateAndDuplicateFlagsThatDoNotDependOnThePage() {
        List<Flag> previous = List.of(Flag.of(FlagCode.ALTERNATE, "Source text mentions an alternate; marked as alternate for review."),
                Flag.of(FlagCode.POSSIBLE_DUPLICATE, "Matches item R-1."));
        ExtractedItem alternate = run(item(Map.of())).items().get(0).item().withAlternate(true);

        assertThat(TakeoffValidator.recheck(alternate, PAGES.get(0), TakeoffValidator.Options.defaults(), previous))
                .containsExactlyElementsOf(previous);
        // Un-ticking "alternate" removes that flag; the duplicate warning stays.
        assertThat(TakeoffValidator.recheck(alternate.withAlternate(false), PAGES.get(0), TakeoffValidator.Options.defaults(), previous))
                .extracting(Flag::code).containsExactly(FlagCode.POSSIBLE_DUPLICATE);
    }

    @Test
    void namesEveryProblemWithAMalformedItem() {
        Map<String, Object> bad = new HashMap<>();
        bad.put("specSection", "07 41 13");

        List<String> reasons = run(bad).rejected().get(0).reasons();

        assertThat(reasons).anyMatch(r -> r.startsWith("description:")).anyMatch(r -> r.startsWith("material:"))
                .anyMatch(r -> r.startsWith("quantity:")).anyMatch(r -> r.startsWith("unit:"))
                .anyMatch(r -> r.startsWith("isAlternate:")).anyMatch(r -> r.startsWith("source:"))
                .anyMatch(r -> r.startsWith("modelConfidence:"));
    }

    @Test
    void rejectsOutOfRangeValuesTheSchemaForbids() {
        assertThat(run(item(Map.of("gauge", 40))).rejected().get(0).reasons()).anyMatch(r -> r.startsWith("gauge:"));
        assertThat(run(item(Map.of("quantity", 0))).rejected().get(0).reasons()).anyMatch(r -> r.startsWith("quantity:"));
        assertThat(run(item(Map.of("material", "unobtainium"))).rejected().get(0).reasons()).anyMatch(r -> r.startsWith("material:"));
        assertThat(run(item(Map.of("modelConfidence", 1.5))).rejected().get(0).reasons()).anyMatch(r -> r.startsWith("modelConfidence:"));
    }
}
