package com.buildassist.service;

import com.buildassist.calculation.CalculationOperation;
import com.buildassist.calculation.SettlementMode;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.ai.openai.api.ResponseFormat;

/** Builds the strict OpenAI response schema for quote extraction from its DTO contract. */
public final class AiQuoteExtractionJsonSchema {

    // Deliberately excludes legacy snapshot aliases and server-owned InputSource values.
    private static final List<String> WORK_SOURCES = List.of(
            "CUSTOMER_DESCRIPTION", "CONTRACTOR_NOTE", "AI_ASSUMPTION");
    private static final List<String> INPUT_SOURCES = List.of(
            "CUSTOMER_DESCRIPTION", "CONTRACTOR_NOTE", "AI_INFERENCE", "AI_ASSUMPTION");
    private static final List<String> UNMAPPED_SOURCES = List.of(
            "CUSTOMER_DESCRIPTION", "CONTRACTOR_NOTE");

    private final ObjectMapper objectMapper;

    public AiQuoteExtractionJsonSchema(ObjectMapper objectMapper) {
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
    }

    public Map<String, Object> create(BeanOutputConverter<?> converter) {
        Map<String, Object> schema = mutableObject(converter.getJsonSchemaMap());
        schema.remove("$schema");
        enforceStrictObjectRequirements(schema);

        nullable(property(schema, "client_name"), "string");
        nullable(property(schema, "message"), "string");

        Map<String, Object> workItem = items(property(schema, "work_items"));
        nullable(property(workItem, "source_evidence"), "string");
        nullable(property(workItem, "requested_quantity"), "number");
        nullable(property(workItem, "requested_unit"), "string");
        nullable(property(workItem, "settlement_evidence"), "string");
        nullable(property(workItem, "explanation"), "string");
        setEnum(property(workItem, "source"), WORK_SOURCES);
        setEnum(property(workItem, "settlement_mode"), enumNames(SettlementMode.values()));

        Map<String, Object> line = items(property(workItem, "proposed_lines"));
        nullable(property(line, "explanation"), "string");
        nullable(property(line, "procurement_output_reference"), "string");
        nullable(property(line, "procurement_package_count_reference"), "string");

        Map<String, Object> plan = property(line, "calculation_plan");
        Map<String, Object> input = items(property(plan, "inputs"));
        nullable(property(input, "value"), "number");
        nullable(property(input, "evidence"), "string");
        setEnum(property(input, "source"), INPUT_SOURCES);

        Map<String, Object> step = items(property(plan, "steps"));
        nullable(property(step, "scale"), "integer");
        nullable(property(step, "output_unit"), "string");
        setEnum(property(step, "operation"), enumNames(CalculationOperation.values()));
        setNullableEnum(property(step, "rounding_mode"), enumNames(RoundingMode.values()));

        Map<String, Object> missingParameter = items(property(workItem, "missing_parameters"));
        nullable(property(missingParameter, "unit"), "string");
        nullable(property(missingParameter, "reason"), "string");
        Map<String, Object> unmappedRequest = items(property(schema, "unmapped_requests"));
        setEnum(property(unmappedRequest, "source"), UNMAPPED_SOURCES);
        nullable(property(unmappedRequest, "reason"), "string");
        return schema;
    }

    public String formatInstructions(Map<String, Object> schema) {
        try {
            return "Return only a JSON object matching this schema exactly. All listed keys are required; "
                    + "use null for fields whose schema permits null. Do not include markdown or commentary.\n"
                    + objectMapper.writeValueAsString(schema);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not serialize the quote extraction JSON Schema.", exception);
        }
    }

    public ResponseFormat responseFormat(Map<String, Object> schema) {
        return ResponseFormat.builder()
                .type(ResponseFormat.Type.JSON_SCHEMA)
                .jsonSchema(ResponseFormat.JsonSchema.builder()
                        .name("ai_quote_extraction")
                        .schema(schema)
                        .strict(true)
                        .build())
                .build();
    }

    private void enforceStrictObjectRequirements(Map<String, Object> schema) {
        if ("object".equals(schema.get("type"))) {
            Map<String, Object> properties = mutableObject(schema.get("properties"));
            schema.put("properties", properties);
            schema.put("required", new ArrayList<>(properties.keySet()));
            schema.put("additionalProperties", false);
            properties.values().forEach(value -> enforceStrictObjectRequirements(mutableObject(value)));
        } else if ("array".equals(schema.get("type"))) {
            enforceStrictObjectRequirements(mutableObject(schema.get("items")));
        }
    }

    private void nullable(Map<String, Object> schema, String type) {
        schema.put("type", List.of(type, "null"));
    }

    private void setEnum(Map<String, Object> schema, List<String> values) {
        schema.put("enum", values);
    }

    private void setNullableEnum(Map<String, Object> schema, List<String> values) {
        schema.put("type", List.of("string", "null"));
        List<Object> nullableValues = new ArrayList<>(values);
        nullableValues.add(null);
        schema.put("enum", nullableValues);
    }

    private List<String> enumNames(Enum<?>[] values) {
        return Arrays.stream(values).map(Enum::name).toList();
    }

    private Map<String, Object> property(Map<String, Object> parent, String name) {
        return mutableObject(mutableObject(parent.get("properties")).get(name));
    }

    private Map<String, Object> items(Map<String, Object> arraySchema) {
        return mutableObject(arraySchema.get("items"));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> mutableObject(Object value) {
        if (!(value instanceof Map<?, ?> map)) {
            throw new IllegalStateException("Generated quote JSON Schema has an unexpected structure.");
        }
        return (Map<String, Object>) map;
    }
}







