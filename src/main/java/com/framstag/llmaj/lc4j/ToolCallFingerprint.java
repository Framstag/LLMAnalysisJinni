package com.framstag.llmaj.lc4j;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.langchain4j.agent.tool.ToolExecutionRequest;

import java.util.Map;
import java.util.TreeMap;

/**
 * Identifies a tool call by its tool name and its arguments, independent of how the arguments were
 * serialized: object keys are sorted recursively and insignificant whitespace is removed, so a call
 * the model repeats with reordered keys or different formatting still counts as the same call.
 */
final class ToolCallFingerprint {

    /**
     * How much of the argument text a rejection reason or a warning may name, so the reason stays a
     * short line and the warning stays a short prefix.
     */
    static final int MAX_ARGUMENT_EXCERPT_LENGTH = 120;

    private static final String SEPARATOR = "\u0000";

    private ToolCallFingerprint() {
    }

    /**
     * The fingerprint of the call: the tool name and the canonical form of its arguments.
     */
    static String of(ToolExecutionRequest request, ObjectMapper mapper) {
        return request.name() + SEPARATOR + canonicalArguments(request.arguments(), mapper);
    }

    /**
     * The canonical form of an argument string: parsed JSON with object keys sorted recursively, or
     * the trimmed raw text when the model wrote arguments that are not JSON.
     */
    static String canonicalArguments(String arguments, ObjectMapper mapper) {
        if (arguments == null || arguments.isBlank()) {
            return "{}";
        }

        try {
            JsonNode parsed = mapper.readTree(arguments);

            return mapper.writer()
                    .without(SerializationFeature.INDENT_OUTPUT)
                    .writeValueAsString(canonicalize(parsed));
        } catch (Exception e) {
            // Arguments that are not JSON cannot be canonicalized. The raw text still identifies a
            // repeated call, and the argument error is answered to the model as before.
            return arguments.trim();
        }
    }

    /**
     * A bounded excerpt of the arguments, for the reason a repeated call was blocked.
     */
    static String argumentExcerpt(ToolExecutionRequest request) {
        String arguments = request.arguments() == null ? "" : request.arguments().trim();

        if (arguments.length() <= MAX_ARGUMENT_EXCERPT_LENGTH) {
            return arguments;
        }

        return arguments.substring(0, MAX_ARGUMENT_EXCERPT_LENGTH - 3) + "...";
    }

    private static JsonNode canonicalize(JsonNode node) {
        if (node.isObject()) {
            Map<String, JsonNode> sortedFields = new TreeMap<>();

            node.fields().forEachRemaining(entry ->
                    sortedFields.put(entry.getKey(), canonicalize(entry.getValue())));

            ObjectNode result = JsonNodeFactory.instance.objectNode();
            sortedFields.forEach(result::set);

            return result;
        }

        if (node.isArray()) {
            ArrayNode result = JsonNodeFactory.instance.arrayNode();

            for (JsonNode element : node) {
                result.add(canonicalize(element));
            }

            return result;
        }

        return node;
    }
}
