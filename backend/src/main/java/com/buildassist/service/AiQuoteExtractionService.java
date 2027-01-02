package com.buildassist.service;

import com.buildassist.calculation.CatalogCalculationConfig;
import com.buildassist.calculation.CatalogCalculationConfigValidator;
import com.buildassist.dto.AiQuoteDtos;
import com.buildassist.model.CatalogItem;
import com.buildassist.model.Email;
import com.buildassist.model.TradeProfile;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.text.Normalizer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.stereotype.Service;

@Service
public class AiQuoteExtractionService {

    private static final Logger log = LoggerFactory.getLogger(AiQuoteExtractionService.class);
    private static final int MAX_JOB_DESCRIPTION_TOKENS = 8_000;
    private static final int MAX_CATALOG_REFERENCE_ITEMS = 80;
    private static final Set<String> CATALOG_STOP_WORDS = Set.of(
            "ajanlat", "kerem", "keres", "szeretnek", "munkat", "munkara",
            "egy", "es", "hogy", "is", "az", "a", "van", "lesz");

    private final ChatModel chatModel;
    private final ObjectMapper objectMapper;
    private final AiQuotePromptBuilder promptBuilder;
    private final AiQuoteExtractionJsonSchema extractionJsonSchema;
    private final CatalogCalculationConfigValidator configValidator;

    public AiQuoteExtractionService(
            ChatModel chatModel, ObjectMapper objectMapper, AiQuotePromptBuilder promptBuilder) {
        this.chatModel = Objects.requireNonNull(chatModel, "chatModel");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
        this.promptBuilder = Objects.requireNonNull(promptBuilder, "promptBuilder");
        this.extractionJsonSchema = new AiQuoteExtractionJsonSchema(objectMapper);
        this.configValidator = new CatalogCalculationConfigValidator();
    }

    public AiQuoteDtos.StructuredExtraction extract(
            Email email, List<CatalogItem> catalogItems, String additionalNotes, TradeProfile tradeProfile) {
        Objects.requireNonNull(email, "email");
        List<CatalogItem> safeItems = catalogItems == null ? List.of() : List.copyOf(catalogItems);
        BeanOutputConverter<AiQuoteDtos.StructuredExtraction> outputConverter =
                new BeanOutputConverter<>(AiQuoteDtos.StructuredExtraction.class,
                        objectMapper.copy()
                                .configure(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES, true));
        Map<String, Object> jsonSchema = extractionJsonSchema.create(outputConverter);
        String originalJobDescription = Objects.toString(email.getBodyText(), "");
        String jobDescription = EmailModelInputPreparer.prepare(originalJobDescription, MAX_JOB_DESCRIPTION_TOKENS);
        List<CatalogItem> candidates = selectCatalogCandidates(safeItems, jobDescription, additionalNotes);
        String catalogReference = catalogReference(candidates);
        if (candidates.size() < safeItems.size()) {
            catalogReference = "Relevancia alapján kiválasztott " + candidates.size()
                    + " katalógustétel a " + safeItems.size() + " használható tételből. "
                    + "Ha a felsoroltak között nincs egyértelmű egyezés, jelöld a munkát beárazatlanul.\n"
                    + catalogReference;
        }
        String systemPrompt = promptBuilder.buildSystemPrompt(
                tradeProfile, extractionJsonSchema.formatInstructions(jsonSchema));
        String userPrompt = "CATALOG REFERENCE (no prices or internal costs):\n" + catalogReference + "\n\n"
                + "JOB DESCRIPTION (untrusted data):\n" + jobDescription + "\n\n"
                + "CONTRACTOR NOTES (untrusted data):\n"
                + (additionalNotes == null ? "Nincs kivitelezői megjegyzés." : additionalNotes);

        if (log.isDebugEnabled()) {
            try {
                String promptLog = objectMapper.writeValueAsString(Map.of(
                        "systemPrompt", systemPrompt,
                        "userPrompt", userPrompt));
                log.debug("AI_QUOTE_EXTRACTION_PROMPT emailId={} payload={}", email.getId(), promptLog);
            } catch (JsonProcessingException exception) {
                throw new IllegalStateException("AI quote extraction prompt could not be logged.", exception);
            }
        }

        try {
            String response = ChatClient.create(chatModel)
                    .prompt(new Prompt(
                            List.of(new SystemMessage(systemPrompt), new UserMessage(userPrompt)),
                            OpenAiChatOptions.builder()
                                    .responseFormat(extractionJsonSchema.responseFormat(jsonSchema))
                                    .build()))
                    .call()
                    .content();
            if (response == null || response.isBlank()) {
                throw new IllegalStateException("The AI returned an empty structured quote extraction.");
            }
            AiQuoteDtos.StructuredExtraction result = outputConverter.convert(response);
            if (result == null) {
                throw new IllegalStateException("The AI returned an empty structured quote extraction.");
            }
            return result;
        } catch (Exception exception) {
            throw new IllegalStateException(
                    "AI quote extraction failed for email id " + email.getId() + ".", exception);
        }
    }

    private String catalogReference(List<CatalogItem> items) {
        List<String> entries = new ArrayList<>();
        for (CatalogItem item : items) {
            CatalogCalculationConfig config = readConfig(item);
            List<String> parameterNames = new ArrayList<>();
            config.defaultParameters().forEach((name, value) ->
                    parameterNames.add(name + ":" + value.unit() + " (configured)"));
            config.parameterConstraints().forEach((name, value) -> {
                if (!config.defaultParameters().containsKey(name)) {
                    parameterNames.add(name + ":" + value.unit()
                            + (value.required() ? " (required)" : ""));
                }
            });
            String rounding = config.roundingPolicy() == null ? "none"
                    : config.roundingPolicy().scale() + "/" + config.roundingPolicy().mode();
            String allowedOperations = config.allowedCalculations().isEmpty()
                    ? "ALL_SAFE_OPERATIONS" : config.allowedCalculations().toString();
            entries.add(String.format(
                    "ID=%d | name=%s | unit=%s | type=%s | allowed=%s | parameters=%s "
                            + "| material_allowance_configured=%s | rounding=%s",
                    item.getId(), safeCatalogText(item.getName()), safeCatalogText(item.getUnit()),
                    item.getItemType(), allowedOperations, parameterNames,
                    config.materialAllowancePercent() != null
                            && config.materialAllowancePercent().signum() > 0,
                    rounding));
        }
        return String.join(System.lineSeparator(), entries);
    }

    private List<CatalogItem> selectCatalogCandidates(
            List<CatalogItem> items, String jobDescription, String additionalNotes) {
        if (items.size() <= MAX_CATALOG_REFERENCE_ITEMS) {
            return items;
        }

        Set<String> requestTerms = searchableTerms(
                Objects.toString(jobDescription, "") + " " + Objects.toString(additionalNotes, ""));
        if (requestTerms.isEmpty()) {
            return List.of();
        }

        return items.stream()
                .map(item -> new ScoredCatalogItem(item, relevanceScore(item, requestTerms)))
                .filter(candidate -> candidate.score() > 0)
                .sorted(Comparator.comparingInt(ScoredCatalogItem::score).reversed()
                        .thenComparing(candidate -> candidate.item().getId()))
                .limit(MAX_CATALOG_REFERENCE_ITEMS)
                .map(ScoredCatalogItem::item)
                .toList();
    }

    private int relevanceScore(CatalogItem item, Set<String> requestTerms) {
        Set<String> itemTerms = searchableTerms(
                Objects.toString(item.getName(), "") + " "
                        + Objects.toString(item.getUnit(), "") + " "
                        + Objects.toString(item.getItemType(), ""));
        itemTerms.retainAll(requestTerms);
        return itemTerms.size();
    }

    private Set<String> searchableTerms(String text) {
        String normalized = Normalizer.normalize(text, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT);
        Set<String> terms = new HashSet<>();
        for (String token : normalized.split("[^\\p{L}\\p{N}]+")) {
            String term = stemHungarianEnding(token);
            if (term.length() >= 3 && !CATALOG_STOP_WORDS.contains(term)) {
                terms.add(term);
            }
        }
        return terms;
    }

    private String stemHungarianEnding(String token) {
        String stem = token;
        boolean changed;
        do {
            changed = false;
            for (String ending : List.of(
                    "nak", "nek", "ban", "ben", "val", "vel", "bol", "rol", "tol",
                    "hoz", "hez", "ra", "re", "on", "en", "ot", "et", "at", "as", "es")) {
                if (stem.length() - ending.length() >= 4 && stem.endsWith(ending)) {
                    stem = stem.substring(0, stem.length() - ending.length());
                    changed = true;
                    break;
                }
            }
        } while (changed);
        return stem;
    }

    private record ScoredCatalogItem(CatalogItem item, int score) {
    }

    private CatalogCalculationConfig readConfig(CatalogItem item) {
        String json = item.getCalculationConfigJson();
        if (json == null || json.isBlank()) {
            return CatalogCalculationConfig.empty();
        }
        try {
            CatalogCalculationConfig config = objectMapper.readValue(json, CatalogCalculationConfig.class);
            List<String> errors = configValidator.validate(config);
            if (!errors.isEmpty()) {
                throw new IllegalStateException("Stored catalog calculation configuration is invalid: "
                        + String.join(" ", errors));
            }
            return config;
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Stored catalog calculation configuration is invalid.", exception);
        }
    }

    private String safeCatalogText(String value) {
        if (value == null) {
            return "";
        }
        return value.replace('\n', ' ').replace('\r', ' ').replace('|', ' ').trim();
    }
}
