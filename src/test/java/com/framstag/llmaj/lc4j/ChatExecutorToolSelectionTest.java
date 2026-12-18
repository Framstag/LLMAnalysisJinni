package com.framstag.llmaj.lc4j;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.framstag.llmaj.config.Config;
import com.framstag.llmaj.json.ObjectMapperFactory;
import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.output.TokenUsage;
import dev.langchain4j.service.tool.ToolArgumentsErrorHandler;
import dev.langchain4j.service.tool.ToolExecutionErrorHandler;
import dev.langchain4j.service.tool.ToolService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Which tool specifications a step sends to the model: exactly the tools the task's whitelist and
 * blacklist permit, on the initial request and on every tool round.
 */
public class ChatExecutorToolSelectionTest {

    private static final ObjectMapper mapper = ObjectMapperFactory.getJSONObjectMapperInstance();

    private static final JsonNode SCHEMA = schema("""
            {"type":"object","properties":{"answer":{"type":"string"}},"required":["answer"]}
            """);

    private static final String RAW_SCHEMA = SCHEMA.toString();

    @TempDir
    Path workspace;

    /** Two tools whose names the tests filter: one is whitelisted, the other is not. */
    public static class TwoTools {
        @Tool("Permitted by the whitelist")
        public String permittedTool(@P("The path") String path) {
            return "permitted " + path;
        }

        @Tool("Not permitted by the whitelist")
        public String otherTool(@P("The path") String path) {
            return "other " + path;
        }
    }

    private static final class ScriptedModel implements ChatModel {
        private final List<AiMessage> script;
        private final List<ChatRequest> requests = new ArrayList<>();

        ScriptedModel(AiMessage... script) {
            this.script = List.of(script);
        }

        @Override
        public ChatResponse chat(ChatRequest chatRequest) {
            requests.add(chatRequest);

            AiMessage answer = script.get(Math.min(requests.size() - 1, script.size() - 1));

            return ChatResponse.builder()
                    .aiMessage(answer)
                    .tokenUsage(new TokenUsage(10, 5, 15))
                    .build();
        }

        List<String> advertisedToolNamesOf(int requestIndex) {
            return requests.get(requestIndex).parameters().toolSpecifications().stream()
                    .map(specification -> specification.name())
                    .toList();
        }

        int requestCount() {
            return requests.size();
        }
    }

    private static JsonNode schema(String json) {
        try {
            return mapper.readTree(json);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static AiMessage toolCall(String name) {
        return AiMessage.from(ToolExecutionRequest.builder()
                .id("1")
                .name(name)
                .arguments("{\"path\":\"\"}")
                .build());
    }

    private static AiMessage answer(String json) {
        return AiMessage.from(json);
    }

    private static ToolService toolService(Object tool) {
        ToolService toolService = new ToolService();
        toolService.tools(List.of(tool));
        toolService.argumentsErrorHandler(ToolArgumentsErrorHandler.sendExceptionMessageToLlm());
        toolService.executionErrorHandler(ToolExecutionErrorHandler.sendExceptionMessageToLlm());

        return toolService;
    }

    private TaskStepOutcome run(ToolFilter filter, ChatModel model) throws IOException {
        Config config = new Config();
        config.setModelName("test-model");

        ChatExecutionContext executionContext = new ChatExecutionContext(config, model,
                toolService(new TwoTools()), filter, mapper, "TestTask", null, workspace);

        List<ChatMessage> messages = new ArrayList<>();
        messages.add(UserMessage.from("Answer the question"));

        return new ChatExecutor().executeMessages(config, executionContext, messages, RAW_SCHEMA, SCHEMA);
    }

    @Test
    void aWhitelistedTaskAdvertisesExactlyTheWhitelistedToolOnEveryRequest() throws IOException {
        ScriptedModel model = new ScriptedModel(
                toolCall("permittedTool"),
                answer("{\"answer\":\"ok\"}"));

        TaskStepOutcome outcome = run(new ToolFilter(List.of("permittedTool"), List.of()), model);

        assertTrue(outcome.isAccepted(), "the step must complete");

        assertEquals(List.of("permittedTool"), model.advertisedToolNamesOf(0),
                "the initial request must carry exactly the whitelisted tool specification");
        assertTrue(model.requestCount() >= 2, "the tool round must have been sent");
        assertEquals(List.of("permittedTool"), model.advertisedToolNamesOf(1),
                "the tool round must carry the same tool specifications as the initial request");
    }

    @Test
    void anUnrestrictedTaskAdvertisesEveryRegisteredTool() throws IOException {
        ScriptedModel model = new ScriptedModel(answer("{\"answer\":\"ok\"}"));

        run(new ToolFilter(List.of(), List.of()), model);

        assertEquals(List.of("otherTool", "permittedTool"), model.advertisedToolNamesOf(0).stream().sorted().toList(),
                "an empty whitelist and an empty blacklist must advertise every registered tool");
    }

    @Test
    void aTaskWithADenyAllBlacklistAdvertisesNoTool() throws IOException {
        ScriptedModel model = new ScriptedModel(answer("{\"answer\":\"ok\"}"));

        run(new ToolFilter(List.of(), List.of(".*")), model);

        assertTrue(model.advertisedToolNamesOf(0).isEmpty(),
                "a blacklist of '.*' must advertise no tool specification");
    }
}
