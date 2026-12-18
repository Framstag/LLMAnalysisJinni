package com.framstag.llmaj.lc4j;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.framstag.llmaj.json.ObjectMapperFactory;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What makes two tool calls the same call: the tool name and the canonical form of the arguments,
 * independent of key order and whitespace.
 */
public class ToolCallFingerprintTest {

    private static final ObjectMapper mapper = ObjectMapperFactory.getJSONObjectMapperInstance();

    private static ToolExecutionRequest request(String name, String arguments) {
        return ToolExecutionRequest.builder()
                .id("1")
                .name(name)
                .arguments(arguments)
                .build();
    }

    @Test
    void keyOrderAndWhitespaceDoNotChangeTheFingerprint() {
        String first = ToolCallFingerprint.of(request("lookup", "{\"key\":\"a\",\"path\":\"\"}"), mapper);
        String second = ToolCallFingerprint.of(request("lookup", "{ \"path\" : \"\", \"key\" : \"a\" }"), mapper);

        assertEquals(first, second, "the same call with reordered keys is still the same call");
    }

    @Test
    void nestedKeyOrderDoesNotChangeTheFingerprint() {
        String first = ToolCallFingerprint.of(
                request("lookup", "{\"key\":\"a\",\"nested\":{\"x\":1,\"y\":2}}"), mapper);
        String second = ToolCallFingerprint.of(
                request("lookup", "{\"nested\":{\"y\":2,\"x\":1},\"key\":\"a\"}"), mapper);

        assertEquals(first, second, "nested objects are canonicalized as well");
    }

    @Test
    void differentArgumentsChangeTheFingerprint() {
        String first = ToolCallFingerprint.of(request("lookup", "{\"key\":\"a\"}"), mapper);
        String second = ToolCallFingerprint.of(request("lookup", "{\"key\":\"b\"}"), mapper);

        assertNotEquals(first, second);
    }

    @Test
    void differentToolNamesChangeTheFingerprint() {
        String first = ToolCallFingerprint.of(request("lookup", "{\"key\":\"a\"}"), mapper);
        String second = ToolCallFingerprint.of(request("other", "{\"key\":\"a\"}"), mapper);

        assertNotEquals(first, second);
    }

    @Test
    void arrayOrderIsKept() {
        String first = ToolCallFingerprint.of(request("lookup", "{\"keys\":[\"a\",\"b\"]}"), mapper);
        String second = ToolCallFingerprint.of(request("lookup", "{\"keys\":[\"b\",\"a\"]}"), mapper);

        assertNotEquals(first, second, "an array is ordered data, so a different order is a different call");
    }

    @Test
    void blankArgumentsCountAsAnEmptyArgumentObject() {
        String blank = ToolCallFingerprint.of(request("lookup", "   "), mapper);
        String empty = ToolCallFingerprint.of(request("lookup", "{}"), mapper);

        assertEquals(empty, blank);
    }

    @Test
    void nonJsonArgumentsStillIdentifyARepeatedCall() {
        String first = ToolCallFingerprint.canonicalArguments(" {\"key\": ", mapper);
        String second = ToolCallFingerprint.canonicalArguments("{\"key\": ", mapper);

        assertEquals(first, second, "raw arguments that are not JSON are compared trimmed");
    }

    @Test
    void argumentExcerptIsBounded() {
        String excerpt = ToolCallFingerprint.argumentExcerpt(request("lookup", "{\"key\":\"" + "x".repeat(500) + "\"}"));

        assertTrue(excerpt.length() <= ToolCallFingerprint.MAX_ARGUMENT_EXCERPT_LENGTH,
                "the excerpt is shown in a reason line, but was " + excerpt.length() + " characters long");
        assertTrue(excerpt.endsWith("..."));
    }
}
