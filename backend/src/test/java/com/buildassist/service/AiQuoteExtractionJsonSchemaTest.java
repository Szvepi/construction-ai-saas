package com.buildassist.service;

import com.buildassist.calculation.CalculationOperation;
import com.buildassist.dto.AiQuoteDtos;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.DeserializationFeature;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.junit.jupiter.api.Test;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.ai.openai.api.ResponseFormat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiQuoteExtractionJsonSchemaTest {

    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
    private final BeanOutputConverter<AiQuoteDtos.StructuredExtraction> converter =
            new BeanOutputConverter<>(AiQuoteDtos.StructuredExtraction.class, objectMapper);
    private final AiQuoteExtractionJsonSchema schemaBuilder = new AiQuoteExtractionJsonSchema(objectMapper);
    private final Map<String, Object> schema = schemaBuilder.create(converter);

    @Test
    void everyObjectRequiresItsDeclaredKeysAndRejectsAdditionalProperties() {
        assertStrictObjects(schema);
    }

    @Test
    void optionalValuesAcceptNullWithoutMakingTheirKeysOptional() {
        assertNullableString("client_name");
        assertNullableString("message");

        Map<String, Object> work = arrayItem(property("work_items"));
        assertNullable(work, "requested_quantity", "number");
        assertNullable(work, "settlement_evidence", "string");
        assertEquals("string", property(work, "settlement_mode").get("type"));
        assertTrue(required(work).contains("settlement_mode"));

        Map<String, Object> line = arrayItem(property(work, "proposed_lines"));
        assertNullable(line, "procurement_output_reference", "string");
        assertNullable(line, "procurement_package_count_reference", "string");

        Map<String, Object> plan = property(line, "calculation_plan");
        Map<String, Object> input = arrayItem(property(plan, "inputs"));
        assertNullable(input, "value", "number");

        Map<String, Object> step = arrayItem(property(plan, "steps"));
        assertNullable(step, "scale", "integer");
        assertNullable(step, "rounding_mode", "string");
    }

    @Test
    void enumValuesMatchBackendEnumsAndKeepAiSourcesRestricted() {
        Map<String, Object> work = arrayItem(property("work_items"));
        Map<String, Object> line = arrayItem(property(work, "proposed_lines"));
        Map<String, Object> plan = property(line, "calculation_plan");
        Map<String, Object> step = arrayItem(property(plan, "steps"));
        Map<String, Object> input = arrayItem(property(plan, "inputs"));
        List<Object> expectedSettlementModes = List.of(
                "UNSPECIFIED", "MATERIAL_AND_LABOR", "LABOR_ONLY", "CUSTOMER_SUPPLIED_MATERIAL");
        assertEquals(expectedSettlementModes, property(work, "settlement_mode").get("enum"));
        assertEquals(enumNames(CalculationOperation.values()),
                property(step, "operation").get("enum"));

        Map<String, Object> roundingMode = property(step, "rounding_mode");
        List<Object> expectedRoundingModes = new ArrayList<>(enumNames(RoundingMode.values()));
        expectedRoundingModes.add(null);
        assertEquals(expectedRoundingModes, roundingMode.get("enum"));

        assertEquals(List.of("CUSTOMER_DESCRIPTION", "CONTRACTOR_NOTE", "AI_ASSUMPTION"),
                property(work, "source").get("enum"));
        assertEquals(List.of("CUSTOMER_DESCRIPTION", "CONTRACTOR_NOTE", "AI_INFERENCE", "AI_ASSUMPTION"),
                property(input, "source").get("enum"));
        assertEquals(List.of("CUSTOMER_DESCRIPTION", "CONTRACTOR_NOTE"),
                property(arrayItem(property("unmapped_requests")), "source").get("enum"));
        assertFalse(((List<?>) property(work, "source").get("enum")).contains("CUSTOMER_EMAIL"));
    }

    @Test
    void openAiResponseFormatUsesTheExactSchemaInStrictJsonSchemaMode() {
        ResponseFormat format = schemaBuilder.responseFormat(schema);

        assertEquals(ResponseFormat.Type.JSON_SCHEMA, format.getType());
        assertEquals("ai_quote_extraction", format.getJsonSchema().getName());
        assertTrue(format.getJsonSchema().getStrict());
        assertEquals(schema, format.getJsonSchema().getSchema());
    }

    @Test
    void dtoConverterAcceptsExplicitNullForOptionalExtractionValues() {
        String response = """
                {
                  "client_name": null,
                  "is_construction_quote_request": true,
                  "message": null,
                  "review_warnings": [],
                  "unmapped_requests": [],
                  "work_items": [{
                    "work_ref": "room-paint",
                    "description": "Szobafestés",
                    "explicitly_requested": true,
                    "source": "CUSTOMER_DESCRIPTION",
                    "source_evidence": "Festés",
                    "requested_quantity": null,
                    "requested_unit": null,
                    "settlement_mode": "UNSPECIFIED",
                    "settlement_evidence": null,
                    "explanation": null,
                    "proposed_lines": [{
                      "line_ref": "paint",
                      "catalog_item_id": 10,
                      "calculation_plan": {
                        "inputs": [{
                          "id": "area",
                          "value": null,
                          "unit": "m2",
                          "source": "AI_ASSUMPTION",
                          "evidence": null
                        }],
                        "steps": [{
                          "id": "result",
                          "operation": "DIRECT",
                          "operands": ["area"],
                          "output_unit": "m2",
                          "scale": null,
                          "rounding_mode": null
                        }],
                        "output_reference": "result",
                        "review_reasons": []
                      },
                      "procurement_output_reference": null,
                      "procurement_package_count_reference": null,
                      "explanation": null,
                      "assumptions": []
                    }],
                    "missing_parameters": [],
                    "assumptions": [],
                    "clarification_questions": []
                  }]
                }
                """;

        AiQuoteDtos.StructuredExtraction extraction = Objects.requireNonNull(converter.convert(response));
        AiQuoteDtos.WorkProposal work = extraction.workItems().getFirst();
        AiQuoteDtos.LineProposal line = work.proposedLines().getFirst();

        assertTrue(extraction.constructionQuoteRequest());
        assertNull(extraction.message());
        assertNull(extraction.clientName());
        assertNull(work.requestedQuantity());
        assertNull(work.settlementEvidence());
        assertEquals("UNSPECIFIED", work.settlementMode());
        assertNull(line.calculationPlan().inputs().getFirst().value());
        assertNull(line.procurementOutputReference());
        assertNull(line.procurementPackageCountReference());
        assertNull(line.calculationPlan().steps().getFirst().scale());
        assertNull(line.calculationPlan().steps().getFirst().roundingMode());
    }

    @Test
    void dtoConverterAcceptsNonConstructionResponseWithMessageAndNullClientName() {
        String response = """
                {"client_name":null,"is_construction_quote_request":false,"message":"Nem építési munka.",
                 "review_warnings":[],"unmapped_requests":[],"work_items":[]}
                """;

        AiQuoteDtos.StructuredExtraction extraction = Objects.requireNonNull(converter.convert(response));

        assertFalse(extraction.constructionQuoteRequest());
        assertEquals("Nem építési munka.", extraction.message());
        assertNull(extraction.clientName());
    }

    @Test
    void strictDtoDecoderRejectsMissingRequiredRootFields() {
        BeanOutputConverter<AiQuoteDtos.StructuredExtraction> strictConverter =
                new BeanOutputConverter<>(AiQuoteDtos.StructuredExtraction.class,
                        objectMapper.copy()
                                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, true)
                                .configure(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES, true));

        assertThrows(RuntimeException.class, () -> strictConverter.convert(
                "{\"client_name\":null,\"is_construction_quote_request\":false}"));
    }

    private void assertNullableString(String name) {
        assertNullable(schema, name, "string");
    }

    private void assertNullable(Map<String, Object> object, String name, String type) {
        assertEquals(List.of(type, "null"), property(object, name).get("type"), name);
        assertTrue(required(object).contains(name), name + " must be present even when its value is null");
    }

    private void assertStrictObjects(Map<String, Object> node) {
        if ("object".equals(node.get("type"))) {
            Map<String, Object> properties = object(node.get("properties"));
            assertEquals(false, node.get("additionalProperties"));
            assertEquals(properties.keySet(), new java.util.LinkedHashSet<>(required(node)));
            properties.values().forEach(value -> assertStrictObjects(object(value)));
        } else if ("array".equals(node.get("type"))) {
            assertStrictObjects(object(node.get("items")));
        }
    }

    private Map<String, Object> property(String name) {
        return property(schema, name);
    }

    private Map<String, Object> property(Map<String, Object> object, String name) {
        return object(object.get("properties")).get(name) instanceof Map<?, ?> value
                ? cast(value) : Map.of();
    }

    private Map<String, Object> arrayItem(Map<String, Object> array) {
        return object(array.get("items"));
    }

    @SuppressWarnings("unchecked")
    private List<String> required(Map<String, Object> object) {
        return (List<String>) object.get("required");
    }

    private List<String> enumNames(Enum<?>[] values) {
        return Arrays.stream(values).map(Enum::name).toList();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> object(Object value) {
        return (Map<String, Object>) value;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> cast(Map<?, ?> value) {
        return (Map<String, Object>) value;
    }
}





