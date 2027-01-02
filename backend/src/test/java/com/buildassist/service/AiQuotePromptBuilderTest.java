package com.buildassist.service;

import com.buildassist.model.TradeProfile;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiQuotePromptBuilderTest {

    private final PromptResourceLoader resourceLoader =
            new PromptResourceLoader(new DefaultResourceLoader());
    private final AiQuotePromptBuilder promptBuilder = new AiQuotePromptBuilder(resourceLoader);

    @Test
    void loadsASeparateGuidanceResourceForEveryPresetProfile() {
        String[] guidanceMarkers = {
                "For paving and earthworks",
                "For electrical work",
                "For painting and drywall work",
                "For plumbing, gas, and building-services work",
                "For masonry and structural work",
                "For tiling",
                "Use only the construction work"
        };

        TradeProfile[] profiles = TradeProfile.values();
        assertEquals(guidanceMarkers.length, profiles.length);
        for (int index = 0; index < profiles.length; index++) {
            String prompt = promptBuilder.buildSystemPrompt(profiles[index], "OUTPUT FORMAT");
            assertTrue(prompt.contains(guidanceMarkers[index]), profiles[index].id());
            assertTrue(prompt.contains("do not impose a fixed response-length limit"));
            assertTrue(prompt.contains("OUTPUT FORMAT"));
        }
    }

    @Test
    void missingOrUnknownProfileUsesTheGeneralGuidance() {
        String generalPrompt = promptBuilder.buildSystemPrompt(TradeProfile.GENERAL, "FORMAT");

        assertEquals(generalPrompt, promptBuilder.buildSystemPrompt((TradeProfile) null, "FORMAT"));
        assertEquals(generalPrompt, promptBuilder.buildSystemPrompt("not-a-profile", "FORMAT"));
    }

    @Test
    void sharedMeasurementAndCalculationGuidanceAppliesToEveryTradeProfile() {
        String[] sharedRules = {
                "Interpret dimensions written in ordinary prose, including decimal commas.",
                "Check both the job description and contractor notes before treating a value as missing",
                "Preserve any quantity that can already be calculated for the selected line",
                "Do not request a quantity breakdown unless it is needed to calculate the selected quote line",
                "represent the numeric estimate as an AI_ASSUMPTION input",
                "Use an explicitly stated total quantity for the complete described scope only once"
        };

        for (TradeProfile profile : TradeProfile.values()) {
            String prompt = promptBuilder.buildSystemPrompt(profile, "FORMAT")
                    .replaceAll("\\s+", " ");
            assertTrue(prompt.contains("CUSTOMER_DESCRIPTION"), profile.id());
            assertTrue(prompt.contains("CONTRACTOR_NOTE"), profile.id());
            assertTrue(prompt.contains("CUSTOMER_DESCRIPTION | CONTRACTOR_NOTE"), profile.id());
            assertTrue(prompt.contains("AVAILABLE ROUNDING MODES:"), profile.id());
            assertTrue(prompt.contains("HALF_UP, HALF_DOWN, HALF_EVEN, UNNECESSARY"), profile.id());
            assertTrue(prompt.contains("CUSTOMER_DESCRIPTION always refers to JOB DESCRIPTION"), profile.id());
            assertTrue(prompt.contains("source_evidence exactly from the corresponding supplied text"), profile.id());
            assertTrue(prompt.contains("Do not paraphrase, translate"), profile.id());
            assertTrue(prompt.contains("settlement_mode=UNSPECIFIED"), profile.id());
            assertTrue(prompt.contains("settlement_evidence must be an exact, contiguous quote"), profile.id());
            assertFalse(prompt.contains("customer-measured"), profile.id());
            assertFalse(prompt.contains("incoming message"), profile.id());
            assertFalse(prompt.contains("CUSTOMER_EMAIL"), profile.id());
            assertFalse(prompt.contains("CUSTOMER_SUPPLEMENT"), profile.id());
            assertFalse(prompt.contains("EMAIL BODY"), profile.id());
            for (String sharedRule : sharedRules) {
                assertTrue(prompt.contains(sharedRule), profile.id() + ": " + sharedRule);
                if (profile == TradeProfile.PAINTING) {
                    assertEquals(1, countOccurrences(prompt, sharedRule),
                            "The painting profile must not repeat shared guidance: " + sharedRule);
                }
            }
        }
    }

    @Test
    void sharedPromptDefinesCalculationOperationsAndGeometryExamples() {
        String prompt = promptBuilder.buildSystemPrompt(TradeProfile.GENERAL, "FORMAT")
                .replaceAll("\\s+", " ");

        assertTrue(prompt.contains("DIRECT: exactly 1 operand; pass its quantity through."));
        assertTrue(prompt.contains("ADD: 2–8 quantities of the same dimension and kind"));
        assertTrue(prompt.contains("DIVIDE: exactly 2 quantities"));
        assertTrue(prompt.contains("12 decimal places using HALF_UP"));
        assertTrue(prompt.contains("PERCENT_ADJUSTMENT: exactly 2 operands"));
        assertTrue(prompt.contains("ROUND_UP_TO_MULTIPLE: exactly 2 quantities"));
        assertTrue(prompt.contains("2 × (length + width) × height"));
        assertTrue(prompt.contains("Ceiling: AREA with length and width inputs"));
        assertTrue(prompt.contains("Volume: VOLUME with length, width, and height inputs"));
        assertTrue(prompt.contains("never provide calculated step results"));
    }

    @Test
    void paintingGuidanceSelectsOneRelevantCatalogItemForCombinedAreas() {
        String paintingPrompt = promptBuilder.buildSystemPrompt(TradeProfile.PAINTING, "FORMAT");
        String normalizedPaintingPrompt = paintingPrompt.replaceAll("\\s+", " ");
        String generalPrompt = promptBuilder.buildSystemPrompt(TradeProfile.GENERAL, "FORMAT");

        assertTrue(normalizedPaintingPrompt.contains(
                "if one compatible catalog item covers the combined task"));
        assertTrue(normalizedPaintingPrompt.contains(
                "add their estimated areas once for that line"));
        assertTrue(normalizedPaintingPrompt.contains(
                "Create separate lines for wall and ceiling only when the supplied scope asks"));
        assertTrue(normalizedPaintingPrompt.contains("calculate its gross area as length x height"));
        assertTrue(normalizedPaintingPrompt.contains(
                "a 4 m by 2.7 m partition has a gross area of 10.8 m2"));
        assertTrue(normalizedPaintingPrompt.contains(
                "assume board on both faces when the number of faces is unspecified"));
        assertTrue(normalizedPaintingPrompt.contains("Calculate requested cavity insulation area once"));
        assertTrue(normalizedPaintingPrompt.contains(
                "do not ask for opening dimensions solely to calculate that provisional quantity"));
        assertTrue(normalizedPaintingPrompt.contains("assume 2 coats"));
        assertTrue(normalizedPaintingPrompt.contains("using a square-equivalent room"));
        assertTrue(normalizedPaintingPrompt.contains(
                "if only a combined floor area is given for multiple rooms"));
        assertTrue(normalizedPaintingPrompt.contains("If ceiling height is missing, use 2.7 m"));
        assertTrue(normalizedPaintingPrompt.contains("include the ceiling by default"));
        assertTrue(normalizedPaintingPrompt.contains("use the floor area as the ceiling area"));
        assertTrue(normalizedPaintingPrompt.contains(
                "do not deduct ordinary door or window openings"));
        assertTrue(normalizedPaintingPrompt.contains(
                "30 m2 of floor area with a 2.7 m ceiling height is about 59.2 m2 of walls"));
        assertTrue(normalizedPaintingPrompt.contains(
                "0.8 m by 2.0 m door leaf, both faces (3.2 m2 per door)"));
        assertTrue(normalizedPaintingPrompt.contains("Explicit dimensions, quantities, layer counts"));
        assertFalse(generalPrompt.contains("square-equivalent room"));
        assertFalse(generalPrompt.contains("include the ceiling by default"));
        assertFalse(generalPrompt.contains("3.2 m2 per door"));
        assertFalse(generalPrompt.contains("DRYWALL PARTITION ESTIMATES"));
        assertTrue(generalPrompt.contains("Keep descriptions factual and trade-neutral."));
        assertFalse(generalPrompt.contains("For a room-level request that includes both wall and ceiling painting"));
    }

    @Test
    void nonPaintingProfilesIncludeTradeSpecificQuantityBoundaries() {
        String pavingPrompt = promptBuilder.buildSystemPrompt(TradeProfile.PAVING, "FORMAT")
                .replaceAll("\\s+", " ");
        String electricalPrompt = promptBuilder.buildSystemPrompt(TradeProfile.ELECTRICAL, "FORMAT")
                .replaceAll("\\s+", " ");
        String plumbingPrompt = promptBuilder.buildSystemPrompt(TradeProfile.PLUMBING, "FORMAT")
                .replaceAll("\\s+", " ");
        String masonryPrompt = promptBuilder.buildSystemPrompt(TradeProfile.MASONRY, "FORMAT")
                .replaceAll("\\s+", " ");
        String tilingPrompt = promptBuilder.buildSystemPrompt(TradeProfile.TILING, "FORMAT")
                .replaceAll("\\s+", " ");
        String generalPrompt = promptBuilder.buildSystemPrompt(TradeProfile.GENERAL, "FORMAT");

        assertTrue(pavingPrompt.contains("calculate volume from a known area and stated thickness/depth"));
        assertTrue(pavingPrompt.contains("Do not infer edging length from surface area"));
        assertTrue(electricalPrompt.contains("a count of devices is not automatically the count"));
        assertTrue(electricalPrompt.contains("do not infer hidden routes from room area, device count"));
        assertTrue(plumbingPrompt.contains("does not establish the number of faucets, outlets, or connection points"));
        assertTrue(plumbingPrompt.contains("do not derive hidden pipe lengths from fixture counts"));
        assertTrue(masonryPrompt.contains("calculate face area from stated length and height"));
        assertTrue(masonryPrompt.contains("Use gross area when an opening is mentioned without dimensions"));
        assertTrue(tilingPrompt.contains("A stated floor area does not establish the wall-tile area"));
        assertTrue(tilingPrompt.contains("Do not assume that all walls or the entire room require waterproofing"));

        assertFalse(generalPrompt.contains("PAVING AND EARTHWORK QUANTITIES"));
        assertFalse(generalPrompt.contains("ELECTRICAL QUANTITIES AND SCOPE"));
        assertFalse(generalPrompt.contains("PLUMBING AND BUILDING-SERVICES QUANTITIES"));
        assertFalse(generalPrompt.contains("MASONRY AND STRUCTURAL QUANTITIES"));
        assertFalse(generalPrompt.contains("TILING SCOPE AND QUANTITIES"));
    }

    private int countOccurrences(String value, String search) {
        int count = 0;
        int index = 0;
        while ((index = value.indexOf(search, index)) >= 0) {
            count++;
            index += search.length();
        }
        return count;
    }

    @Test
    void missingRequiredPromptResourceFailsExplicitly() {
        assertThrows(IllegalStateException.class,
                () -> resourceLoader.loadRequired("prompts/quote-extraction/missing.txt"));
    }
}
