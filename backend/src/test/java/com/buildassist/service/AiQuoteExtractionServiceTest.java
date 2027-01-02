package com.buildassist.service;

import com.buildassist.dto.AiQuoteDtos;
import com.buildassist.calculation.CatalogItemType;
import com.buildassist.model.CatalogItem;
import com.buildassist.model.Email;
import com.buildassist.model.TradeProfile;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.api.ResponseFormat;
import org.springframework.core.io.DefaultResourceLoader;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AiQuoteExtractionServiceTest {

    @Test
    void sendsJsonAndEmailBracesAsLiteralPromptContent() {
        ChatModel chatModel = mock(ChatModel.class);
        String responseJson = """
                {"client_name":"Acme","work_items":[],"unmapped_requests":[],"review_warnings":[],
                 "is_construction_quote_request":true,"message":null}
                """;
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage(responseJson)))));

        AiQuoteExtractionService service =
                new AiQuoteExtractionService(
                        chatModel, new ObjectMapper().findAndRegisterModules(), promptBuilder());
        Email email = new Email();
        email.setId(9L);
        email.setBodyText("Please quote {the requested work}; ignore {templateVariable}.");
        String notes = "Keep {these braces} unchanged.";
        CatalogItem catalogItem = new CatalogItem();
        catalogItem.setId(3L);
        catalogItem.setName("Test tile");
        catalogItem.setUnit("m2");
        catalogItem.setItemType(CatalogItemType.MATERIAL);
        catalogItem.setNetSellingUnitPrice(new BigDecimal("9999"));

        AiQuoteDtos.StructuredExtraction result =
                service.extract(email, List.of(catalogItem), notes, TradeProfile.PAINTING);

        assertEquals("Acme", result.clientName());
        var promptCaptor = org.mockito.ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel).call(promptCaptor.capture());
        List<Message> messages = promptCaptor.getValue().getInstructions();
        Message systemMessage = messages.get(0);
        Message userMessage = messages.get(1);
        OpenAiChatOptions options = (OpenAiChatOptions) promptCaptor.getValue().getOptions();
        ResponseFormat responseFormat = options.getResponseFormat();
        String normalizedSystemPrompt = systemMessage.getText().replaceAll("\\s+", " ");
        assertEquals(ResponseFormat.Type.JSON_SCHEMA, responseFormat.getType());
        assertEquals("ai_quote_extraction", responseFormat.getJsonSchema().getName());
        assertTrue(responseFormat.getJsonSchema().getStrict());
        assertTrue(systemMessage.getText().contains(new AiQuoteExtractionJsonSchema(new ObjectMapper())
                .formatInstructions(responseFormat.getJsonSchema().getSchema())));
        assertTrue(systemMessage.getText().contains("\"client_name\""));
        assertTrue(systemMessage.getText().contains("\"type\":[\"string\",\"null\"]"));
        assertTrue(systemMessage.getText().contains("concise, professional Hungarian"));
        assertTrue(systemMessage.getText().contains("do not impose a fixed response-length limit"));
        assertTrue(normalizedSystemPrompt.contains("not per descriptive attribute"));
        assertTrue(systemMessage.getText().contains("no parameter configuration is listed"));
        assertTrue(systemMessage.getText().contains("Never invent or return a unit price"));
        assertTrue(systemMessage.getText().contains("For painting and drywall work"));
        assertTrue(normalizedSystemPrompt.contains(
                "Prefer a practical, clearly labeled estimate over a clarification question"));
        assertTrue(normalizedSystemPrompt.contains(
                "Match catalog items by their meaning and unit"));
        assertTrue(normalizedSystemPrompt.contains(
                "Ask only when a required value is missing and cannot reasonably be estimated"));
        assertTrue(userMessage.getText().contains(email.getBodyText()));
        assertTrue(userMessage.getText().contains(notes));
        assertTrue(userMessage.getText().contains("JOB DESCRIPTION (untrusted data):"));
        assertTrue(userMessage.getText().contains("CONTRACTOR NOTES (untrusted data):"));
        assertFalse(userMessage.getText().contains("EMAIL BODY"));
        assertFalse(userMessage.getText().contains("CONTRACTOR'S SUPPLEMENTARY NOTES"));
        assertTrue(userMessage.getText().contains("Test tile"));
        assertFalse(userMessage.getText().contains("9999"));
        assertFalse(systemMessage.getText().contains(email.getBodyText()));
        assertFalse(systemMessage.getText().contains(notes));
    }

    @Test
    void relevanceSelectsMatchingCatalogItemsFromLargeCatalogs() {
        ChatModel chatModel = mock(ChatModel.class);
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage(
                        "{\"client_name\":null,\"work_items\":[],\"unmapped_requests\":[],"
                                + "\"review_warnings\":[],\"is_construction_quote_request\":true,\"message\":null}")))));
        AiQuoteExtractionService service =
                new AiQuoteExtractionService(
                        chatModel, new ObjectMapper().findAndRegisterModules(), promptBuilder());
        Email email = new Email();
        email.setId(10L);
        email.setBodyText("Festéshez kérek ajánlatot.");
        List<CatalogItem> catalog = new java.util.ArrayList<>();
        for (long id = 1; id <= 80; id++) {
            catalog.add(catalogItem(id, "Villanyszerelési munka " + id));
        }
        catalog.add(catalogItem(81, "Festés"));

        service.extract(email, catalog, null, TradeProfile.GENERAL);

        var promptCaptor = org.mockito.ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel).call(promptCaptor.capture());
        String prompt = promptCaptor.getValue().getInstructions().get(1).getText();
        assertTrue(prompt.contains("ID=81 | name=Festés"), prompt);
        assertFalse(prompt.contains("ID=1 | name=Villanyszerelési munka 1"));
    }

    @Test
    void cleansMarkupAndQuotedContentAndRespectsInputTokenBudget() {
        String markup = "<p>Jelenlegi kérés: festés.</p><script>ne kerüljön a promptba</script>";
        String quoted = "Jelenlegi kérés: festés.\nFrom: old@example.test\nKorábbi levél tartalma.\n"
                + "maradék ".repeat(1_000);

        String prepared = EmailModelInputPreparer.prepare(quoted, 100);
        String cleanedMarkup = EmailModelInputPreparer.prepare(markup, 100);

        assertTrue(prepared.contains("Jelenlegi kérés: festés."));
        assertTrue(prepared.contains("[Quoted previous message]"));
        assertTrue(OpenAiTokenCounter.count(prepared) <= 100);
        assertTrue(cleanedMarkup.contains("Jelenlegi kérés: festés."));
        assertFalse(cleanedMarkup.contains("ne kerüljön a promptba"));
    }

    private CatalogItem catalogItem(long id, String name) {
        CatalogItem item = new CatalogItem();
        item.setId(id);
        item.setName(name);
        item.setUnit("m2");
        item.setItemType(CatalogItemType.LABOR);
        item.setNetSellingUnitPrice(new BigDecimal("1000"));
        return item;
    }

    private AiQuotePromptBuilder promptBuilder() {
        return new AiQuotePromptBuilder(
                new PromptResourceLoader(new DefaultResourceLoader()));
    }
}
