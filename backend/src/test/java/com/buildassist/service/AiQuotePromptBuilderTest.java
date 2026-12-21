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
                "choose the more relevant single item"));
        assertTrue(normalizedPaintingPrompt.contains(
                "Do not add a review warning or clarification just to tell the contractor"));
        assertTrue(normalizedPaintingPrompt.contains(
                "Create separate lines for different surfaces only when the customer explicitly asks"));
        assertTrue(generalPrompt.contains("Keep descriptions factual and trade-neutral."));
        assertFalse(generalPrompt.contains("kb 45 m2 a két szoba összesen, mennyezettel együtt"));
    }

    @Test
    void missingRequiredPromptResourceFailsExplicitly() {
        assertThrows(IllegalStateException.class,
                () -> resourceLoader.loadRequired("prompts/quote-extraction/missing.txt"));
    }
}
