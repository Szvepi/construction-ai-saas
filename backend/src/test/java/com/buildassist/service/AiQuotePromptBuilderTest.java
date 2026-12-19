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
    void paintingGuidanceUsesCombinedAreasWithoutAskingForAnUnneededBreakdown() {
        String paintingPrompt = promptBuilder.buildSystemPrompt(TradeProfile.PAINTING, "FORMAT");
        String generalPrompt = promptBuilder.buildSystemPrompt(TradeProfile.GENERAL, "FORMAT");

        assertTrue(paintingPrompt.contains(
                "kb 45 m2 a két szoba összesen, mennyezettel együtt"));
        assertTrue(paintingPrompt.contains(
                "means 45 m2 total for both rooms' walls and"));
        assertTrue(paintingPrompt.contains(
                "use the stated total exactly once in a suitable"));
        assertTrue(paintingPrompt.contains(
                "a separate measurement is required by the catalog calculation"));
        assertTrue(generalPrompt.contains("Keep descriptions factual and trade-neutral."));
        assertFalse(generalPrompt.contains("kb 45 m2 a két szoba összesen, mennyezettel együtt"));
    }

    @Test
    void missingRequiredPromptResourceFailsExplicitly() {
        assertThrows(IllegalStateException.class,
                () -> resourceLoader.loadRequired("prompts/quote-extraction/missing.txt"));
    }
}
