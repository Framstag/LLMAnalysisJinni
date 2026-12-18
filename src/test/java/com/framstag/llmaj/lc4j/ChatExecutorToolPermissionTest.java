package com.framstag.llmaj.lc4j;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.framstag.llmaj.config.Config;
import com.framstag.llmaj.json.ObjectMapperFactory;
import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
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
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Which tools of a step may run: the tools the task's whitelist and blacklist permit and nothing
 * else, even when the shared tool service registers the requested tool.
 */
public class ChatExecutorToolPermissionTest {

    private static final ObjectMapper mapper = ObjectMapperFactory.getJSONObjectMapperInstance();

    private static final JsonNode SCHEMA = schema("""
            {"type":"object","properties":{"answer":{"type":"string"}},"required":["answer"]}
            """);

    private static final String RAW_SCHEMA = SCHEMA.toString();

    @TempDir
    Path workspace;

    /** Two tools: the tests whitelist one of them and call the other. */
    public static class TwoTools {
        private int permittedExecutions;
        private int otherExecutions;

        @Tool("Permitted by the whitelist")
        public String permittedTool(@P("The path") String path) {
            permittedExecutions++;
            return "permitted " + path;
        }

        @Tool("Not permitted by the whitelist")
        public String otherTool(@P("The path") String path) {
            otherExecutions++;
            return "other " + path;
        }

        int permittedExecutions() {
            return permittedExecutions;
        }

        int otherExecutions() {
            return otherExecutions;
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

        int requestCount() {
            return requests.size();
        }

        List<String> toolResultTexts() {
            List<String> texts = new ArrayList<>();

            for (ChatRequest request : requests) {
                for (ChatMessage message : request.messages()) {
                    if (message instanceof ToolExecutionResultMessage toolResult) {
                        texts.add(toolResult.text());
                    }
                }
            }

            return texts;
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

    private TaskStepOutcome run(ToolFilter filter, TwoTools tools, ChatModel model) throws IOException {
        Config config = new Config();
        config.setModelName("test-model");

        ChatExecutionContext executionContext = new ChatExecutionContext(config, model,
                toolService(tools), filter, mapper, "TestTask", null, workspace);

        List<ChatMessage> messages = new LinkedList<>();
        messages.add(UserMessage.from("Answer the question"));

        return new ChatExecutor().executeMessages(config, executionContext, messages, RAW_SCHEMA, SCHEMA);
    }

    private static ToolFilter whitelistPermittedTool() {
        return new ToolFilter(List.of("permittedTool"), List.of());
    }

    @Test
    void aRegisteredToolOutsideTheWhitelistIsNotExecuted() throws IOException {
        TwoTools tools = new TwoTools();
        ScriptedModel model = new ScriptedModel(
                toolCall("otherTool"),
                answer("{\"answer\":\"ok\"}"));

        TaskStepOutcome outcome = run(whitelistPermittedTool(), tools, model);

        assertEquals(0, tools.otherExecutions(),
                "a tool the task does not permit must not run even though the tool service registers it");
        assertTrue(outcome.isAccepted(), "the refused call must not end the step");
    }

    @Test
    void aRefusedCallIsAnsweredWithThePermittedToolNames() throws IOException {
        TwoTools tools = new TwoTools();
        ScriptedModel model = new ScriptedModel(
                toolCall("otherTool"),
                answer("{\"answer\":\"ok\"}"));

        run(whitelistPermittedTool(), tools, model);

        List<String> results = model.toolResultTexts();
        assertFalse(results.isEmpty(), "the model must receive a tool result for the refused call");
        String result = results.getFirst();
        assertTrue(result.contains("otherTool"), "the result must name the requested tool, was: " + result);
        assertTrue(result.contains("permittedTool"),
                "the result must name the tools permitted for the task, was: " + result);
    }

    @Test
    void aPermittedToolInTheSameTaskIsStillExecuted() throws IOException {
        TwoTools tools = new TwoTools();
        ScriptedModel model = new ScriptedModel(
                toolCall("permittedTool"),
                answer("{\"answer\":\"ok\"}"));

        TaskStepOutcome outcome = run(whitelistPermittedTool(), tools, model);

        assertEquals(1, tools.permittedExecutions(), "a permitted tool must run as before");
        assertEquals(0, tools.otherExecutions());
        assertTrue(outcome.isAccepted());
    }

    @Test
    void theModelCanCorrectARefusedCallToAPermittedTool() throws IOException {
        TwoTools tools = new TwoTools();
        ScriptedModel model = new ScriptedModel(
                toolCall("otherTool"),
                toolCall("permittedTool"),
                answer("{\"answer\":\"ok\"}"));

        TaskStepOutcome outcome = run(whitelistPermittedTool(), tools, model);

        assertEquals(0, tools.otherExecutions(), "the refused tool must never run");
        assertEquals(1, tools.permittedExecutions(), "the corrected call must run");
        assertTrue(outcome.isAccepted());
    }

    @Test
    void aToolTheBlacklistRemovesIsNotExecuted() throws IOException {
        TwoTools tools = new TwoTools();
        ScriptedModel model = new ScriptedModel(
                toolCall("otherTool"),
                answer("{\"answer\":\"ok\"}"));

        run(new ToolFilter(List.of(".*"), List.of("other.*")), tools, model);

        assertEquals(0, tools.otherExecutions(), "a blacklisted tool must not run");
    }

    @Test
    void theRefusalIsReportedAndDiffersFromTheUnknownToolReport() throws IOException {
        ch.qos.logback.classic.Logger logger =
                (ch.qos.logback.classic.Logger) LoggerFactory.getLogger(ChatExecutor.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);

        try {
            TwoTools tools = new TwoTools();
            ScriptedModel model = new ScriptedModel(
                    toolCall("otherTool"),
                    answer("{\"answer\":\"ok\"}"));

            run(whitelistPermittedTool(), tools, model);

            List<String> refused = appender.list.stream()
                    .filter(event -> event.getLevel() == Level.WARN)
                    .map(ILoggingEvent::getFormattedMessage)
                    .filter(text -> text.contains("otherTool"))
                    .toList();

            assertFalse(refused.isEmpty(), "a refused call must be reported");
            assertTrue(refused.stream().anyMatch(text -> text.contains("whitelist")),
                    "the report must state that the task whitelist refused the tool, was: " + refused);
        } finally {
            logger.detachAppender(appender);
        }

        ListAppender<ILoggingEvent> unknownAppender = new ListAppender<>();
        unknownAppender.start();
        logger.addAppender(unknownAppender);

        try {
            TwoTools tools = new TwoTools();
            ScriptedModel model = new ScriptedModel(
                    toolCall("noSuchTool"),
                    answer("{\"answer\":\"ok\"}"));

            run(whitelistPermittedTool(), tools, model);

            List<String> unknown = unknownAppender.list.stream()
                    .filter(event -> event.getLevel() == Level.WARN)
                    .map(ILoggingEvent::getFormattedMessage)
                    .filter(text -> text.contains("noSuchTool"))
                    .toList();

            assertFalse(unknown.isEmpty(), "an unknown tool name must be reported");
            assertTrue(unknown.stream().noneMatch(text -> text.contains("whitelist")),
                    "the unknown-tool report must stay distinct from a refusal, was: " + unknown);
        } finally {
            logger.detachAppender(unknownAppender);
        }
    }

    @Test
    void repeatedRefusedCallsReachTheToolRoundBound() throws IOException {
        TwoTools tools = new TwoTools();
        Config config = new Config();
        config.setModelName("test-model");
        config.setMaxToolRoundTrips(2);

        ScriptedModel model = new ScriptedModel(toolCall("otherTool"));

        ChatExecutionContext executionContext = new ChatExecutionContext(config, model,
                toolService(tools), whitelistPermittedTool(), mapper, "TestTask", null, workspace);

        List<ChatMessage> messages = new LinkedList<>();
        messages.add(UserMessage.from("Answer the question"));

        TaskStepOutcome outcome = new ChatExecutor()
                .executeMessages(config, executionContext, messages, RAW_SCHEMA, SCHEMA);

        assertFalse(outcome.isAccepted(), "repeated refused calls must reach the round bound and reject");
        assertEquals(0, tools.otherExecutions(), "the refused tool must never run");
        assertTrue(model.toolResultTexts().stream().allMatch(text -> text.contains("permittedTool")),
                "every refused call must have been answered with the permitted tool names");
    }

    @Test
    void anEmptyWhitelistAndEmptyBlacklistPermitEveryRegisteredTool() throws IOException {
        TwoTools tools = new TwoTools();
        ScriptedModel model = new ScriptedModel(
                toolCall("otherTool"),
                answer("{\"answer\":\"ok\"}"));

        TaskStepOutcome outcome = run(new ToolFilter(List.of(), List.of()), tools, model);

        assertEquals(1, tools.otherExecutions());
        assertTrue(outcome.isAccepted());
    }

    @Test
    void aDenyAllBlacklistRefusesEveryCall() throws IOException {
        TwoTools tools = new TwoTools();
        ScriptedModel model = new ScriptedModel(
                toolCall("permittedTool"),
                answer("{\"answer\":\"ok\"}"));

        run(new ToolFilter(List.of(), List.of(".*")), tools, model);

        assertEquals(0, tools.permittedExecutions(), "a blacklist of '.*' must refuse every tool");
        assertTrue(model.toolResultTexts().stream().anyMatch(text -> text.contains("not permitted")),
                "the model must be told that the tool is not permitted");
    }
}
