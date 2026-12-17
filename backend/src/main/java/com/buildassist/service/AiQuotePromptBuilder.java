package com.buildassist.service;

import com.buildassist.model.TradeProfile;
import java.util.EnumMap;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class AiQuotePromptBuilder {

    private static final String BASE_PROMPT = "prompts/quote-extraction/base.txt";

    private final String basePrompt;
    private final Map<TradeProfile, String> tradeGuidance;

    public AiQuotePromptBuilder(PromptResourceLoader resourceLoader) {
        basePrompt = resourceLoader.loadRequired(BASE_PROMPT);
        tradeGuidance = new EnumMap<>(TradeProfile.class);
        for (TradeProfile profile : TradeProfile.values()) {
            tradeGuidance.put(profile, resourceLoader.loadRequired(
                    "prompts/quote-extraction/profiles/" + profile.id() + ".txt"));
        }
    }

    public String buildSystemPrompt(TradeProfile profile, String outputFormat) {
        return buildSystemPrompt(profile == null ? null : profile.id(), outputFormat);
    }

    String buildSystemPrompt(String profileId, String outputFormat) {
        TradeProfile profile = TradeProfile.fromIdOrGeneral(profileId);
        return basePrompt
                + "\n\nTRADE-SPECIFIC GUIDANCE:\n"
                + tradeGuidance.get(profile)
                + "\n\nRESPONSE FORMAT:\n"
                + outputFormat;
    }
}
