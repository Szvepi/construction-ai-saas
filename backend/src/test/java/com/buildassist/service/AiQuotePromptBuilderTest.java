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
    void paintingGuidanceSelectsOneRelevantCatalogItemForCombinedAreas() {
        String paintingPrompt = promptBuilder.buildSystemPrompt(TradeProfile.PAINTING, "FORMAT");
        String normalizedPaintingPrompt = paintingPrompt.replaceAll("\\s+", " ");
        String generalPrompt = promptBuilder.buildSystemPrompt(TradeProfile.GENERAL, "FORMAT");

        assertTrue(normalizedPaintingPrompt.contains(
                "kb 45 m2 a két szoba összesen, mennyezettel együtt"));
        assertTrue(normalizedPaintingPrompt.contains(
                "select the single most relevant item with a compatible unit"));
        assertTrue(normalizedPaintingPrompt.contains(
                "add their estimated areas once for that line"));
        assertTrue(normalizedPaintingPrompt.contains(
                "choose the more relevant single item"));
        assertTrue(normalizedPaintingPrompt.contains(
                "Do not add a review warning or clarification just to tell the contractor"));
        assertTrue(normalizedPaintingPrompt.contains(
                "Create separate lines for different surfaces only when the customer explicitly asks"));
        assertTrue(normalizedPaintingPrompt.contains(
                "\"4 méter hosszú, 2,7 magas\" provides a length of 4 m and a height of 2.7 m"));
        assertTrue(normalizedPaintingPrompt.contains(
                "cite the full exact phrase \"4 méter hosszú, 2,7 magas\" as evidence"));
        assertTrue(normalizedPaintingPrompt.contains(
                "Never ask again for a dimension already stated in either source"));
        assertTrue(normalizedPaintingPrompt.contains("calculate its gross area as length x height"));
        assertTrue(normalizedPaintingPrompt.contains(
                "a 4 m by 2.7 m partition has a gross area of 10.8 m2"));
        assertTrue(normalizedPaintingPrompt.contains(
                "Do not leave a computable partition area only in an explanation or clarification"));
        assertTrue(normalizedPaintingPrompt.contains(
                "keep that quantity even if another detail needed for the full quote is missing"));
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
                "Represent the resulting numeric wall area as an AI_ASSUMPTION input"));
        assertTrue(normalizedPaintingPrompt.contains(
                "30 m2 of floor area with a 2.7 m ceiling height is about 59.2 m2 of walls"));
        assertTrue(normalizedPaintingPrompt.contains(
                "0.8 m by 2.0 m door leaf, both faces (3.2 m2 per door)"));
        assertTrue(normalizedPaintingPrompt.contains("Explicit customer dimensions, quantities"));
        assertFalse(generalPrompt.contains("square-equivalent room"));
        assertFalse(generalPrompt.contains("include the ceiling by default"));
        assertFalse(generalPrompt.contains("3.2 m2 per door"));
        assertFalse(generalPrompt.contains("DRYWALL PARTITION ESTIMATES"));
        assertTrue(generalPrompt.contains("Keep descriptions factual and trade-neutral."));
        assertFalse(generalPrompt.contains("kb 45 m2 a két szoba összesen, mennyezettel együtt"));
    }

    @Test
    void missingRequiredPromptResourceFailsExplicitly() {
        assertThrows(IllegalStateException.class,
                () -> resourceLoader.loadRequired("prompts/quote-extraction/missing.txt"));
    }
}
