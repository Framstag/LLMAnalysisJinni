package com.framstag.llmaj.lc4j;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.framstag.llmaj.config.Config;
import com.framstag.llmaj.display.ProgressCallback;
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
import org.slf4j.MDC;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What the tool loop does with a call the model repeats: a call repeated directly in sequence is
 * blocked and rejects the attempt, while a call repeated after other calls runs and carries a
 * warning in its result.
 */
public class ChatExecutorRepeatedToolCallTest {

    private static final ObjectMapper mapper = ObjectMapperFactory.getJSONObjectMapperInstance();

    private static final JsonNode SCHEMA = schema("""
            {"type":"object","properties":{"answer":{"type":"string"}},"required":["answer"]}
            """);

    private static final String RAW_SCHEMA = SCHEMA.toString();

    /** The tool name is the method name of the annotated method. */
    private static final String TOOL_NAME = "lookup";

    @TempDir
    Path workspace;

    public static class LookupTool {
        private final List<String> calls = new ArrayList<>();

        @Tool("Looks up a value by key")
        public String lookup(@P("The key to look up") String key,
                             @P("An optional path") String path) {
            calls.add(key + "@" + path);

            return "value for " + key;
        }

        int executions() {
            return calls.size();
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

            return ChatResponse.builder()
                    .aiMessage(script.get(Math.min(requests.size() - 1, script.size() - 1)))
                    .tokenUsage(new TokenUsage(10, 5, 15))
                    .build();
        }

        int requestCount() {
            return requests.size();
        }

        String lastUserMessage() {
            for (ChatMessage message : requests.getLast().messages().reversed()) {
                if (message instanceof UserMessage userMessage) {
                    return userMessage.singleText();
                }
            }

            return null;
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

    private static final class RecordingCallback implements ProgressCallback {
        private final List<String> retries = new ArrayList<>();

        @Override
        public void onRetry(String taskId, Integer loopIndex, int attempt, int maxAttempts, String reason) {
            retries.add(attempt + "/" + maxAttempts + " " + reason);
        }

        @Override
        public void onComplete(String taskId, Integer loopIndex) { }

        @Override public void onRequestSent(String taskId, Integer loopIndex) { }
        @Override public void onResponseReceived(String taskId, Integer loopIndex) { }
        @Override public void onToolCall(String taskId, Integer loopIndex, String toolName) { }
        @Override public void onToolResult(String taskId, Integer loopIndex, String toolName) { }
        @Override public void onTokenUsage(String taskId, Integer loopIndex, TokenUsage tokenUsage) { }
        @Override public void onError(String taskId, Integer loopIndex, String errorMessage) { }
    }

    private static JsonNode schema(String json) {
        try {
            return mapper.readTree(json);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static ToolExecutionRequest request(String id, String key, String path) {
        return ToolExecutionRequest.builder()
                .id(id)
                .name(TOOL_NAME)
                .arguments("{\"key\":\"" + key + "\",\"path\":\"" + path + "\"}")
                .build();
    }

    private static AiMessage toolCall(String key, String path) {
        return AiMessage.from(request("1", key, path));
    }

    private static AiMessage answer(String json) {
        return AiMessage.from(json);
    }

    private ToolService toolService(LookupTool tool) {
        ToolService toolService = new ToolService();
        toolService.tools(List.of(tool));
        toolService.argumentsErrorHandler(ToolArgumentsErrorHandler.sendExceptionMessageToLlm());
        toolService.executionErrorHandler(ToolExecutionErrorHandler.sendExceptionMessageToLlm());

        return toolService;
    }

    private Config config() {
        Config config = new Config();
        config.setModelName("test-model");

        return config;
    }

    private ChatExecutionContext context(Config config, ToolService toolService, ChatModel model) {
        return new ChatExecutionContext(config, model, toolService,
                new ToolFilter(List.of(), List.of()), mapper, "TestTask", null, workspace);
    }

    private TaskStepOutcome run(ChatExecutionContext executionContext) throws IOException {
        List<ChatMessage> messages = new LinkedList<>();
        messages.add(UserMessage.from("Answer the question"));

        return new ChatExecutor().executeMessages(executionContext.getConfig(), executionContext, messages,
                RAW_SCHEMA, SCHEMA);
    }

    private TaskStepOutcome run(LookupTool tool, ChatModel model) throws IOException {
        Config config = config();

        return run(context(config, toolService(tool), model));
    }

    @Test
    void consecutiveIdenticalCallIsBlockedAndRejectsTheAttempt() throws IOException {
        LookupTool tool = new LookupTool();
        ScriptedModel model = new ScriptedModel(
                toolCall("a", ""),
                toolCall("a", ""),
                answer("{\"answer\":\"ok\"}"));

        TaskStepOutcome outcome = run(tool, model);

        assertFalse(outcome.isAccepted(), "the attempt must be rejected when the call is repeated in sequence");
        assertEquals(StepFailureReason.REPEATED_TOOL_CALL, outcome.failure().reason());
        assertEquals(1, tool.executions(), "the repeated call must not be executed");
        assertEquals(2, model.requestCount(), "the model must not be asked again after the blocked round");
        assertTrue(outcome.failure().message().contains(TOOL_NAME),
                "the rejection must name the repeated tool, got: " + outcome.failure().message());
        assertTrue(outcome.failure().message().contains("a"),
                "the rejection must carry the repeated arguments, got: " + outcome.failure().message());
        assertTrue(outcome.failure().displayMessage().length() <= TaskStepFailure.MAX_DISPLAY_LENGTH,
                "the rejection is shown on one line of the display");
    }

    @Test
    void equivalentArgumentsCountAsTheSameCall() throws IOException {
        LookupTool tool = new LookupTool();
        ScriptedModel model = new ScriptedModel(
                AiMessage.from(request("1", "a", "")),
                AiMessage.from(ToolExecutionRequest.builder()
                        .id("2")
                        .name(TOOL_NAME)
                        .arguments("{ \"path\" : \"\", \"key\" : \"a\" }")
                        .build()),
                answer("{\"answer\":\"ok\"}"));

        TaskStepOutcome outcome = run(tool, model);

        assertFalse(outcome.isAccepted(), "reordered keys and whitespace are the same call");
        assertEquals(StepFailureReason.REPEATED_TOOL_CALL, outcome.failure().reason());
        assertEquals(1, tool.executions());
    }

    @Test
    void duplicateCallWithinOneRoundIsBlocked() throws IOException {
        LookupTool tool = new LookupTool();
        ScriptedModel model = new ScriptedModel(
                AiMessage.from(List.of(request("1", "a", ""), request("2", "a", ""))),
                answer("{\"answer\":\"ok\"}"));

        TaskStepOutcome outcome = run(tool, model);

        assertFalse(outcome.isAccepted(), "two identical calls in one round have no call in between");
        assertEquals(StepFailureReason.REPEATED_TOOL_CALL, outcome.failure().reason());
        assertEquals(0, tool.executions(), "no call of the blocked round may run");
    }

    @Test
    void sameToolWithDifferentArgumentsConsecutivelyIsAllowed() throws IOException {
        LookupTool tool = new LookupTool();
        ScriptedModel model = new ScriptedModel(
                toolCall("a", ""),
                toolCall("b", ""),
                answer("{\"answer\":\"ok\"}"));

        TaskStepOutcome outcome = run(tool, model);

        assertTrue(outcome.isAccepted(), "a different argument is a different call");
        assertEquals(2, tool.executions());
    }

    @Test
    void blockedAttemptWritesItsChatLog() throws IOException {
        LookupTool tool = new LookupTool();
        ScriptedModel model = new ScriptedModel(
                toolCall("a", ""),
                toolCall("a", ""));

        run(tool, model);

        Path logFile = workspace.resolve("logs").resolve("TestTask.log");

        assertTrue(Files.exists(logFile), "the blocked attempt must leave its chat log, looked for " + logFile);
        assertTrue(Files.readString(logFile).contains(TOOL_NAME),
                "the log must hold the repeated tool call, so a further attempt can be told about it");
    }

    @Test
    void repeatAfterOtherCallsIsExecutedWithWarning() throws IOException {
        LookupTool tool = new LookupTool();
        ScriptedModel model = new ScriptedModel(
                toolCall("a", ""),
                toolCall("b", ""),
                toolCall("a", ""),
                answer("{\"answer\":\"ok\"}"));

        TaskStepOutcome outcome = run(tool, model);

        assertTrue(outcome.isAccepted(), "a repeat after other calls is allowed in case the state changed");
        assertEquals(3, tool.executions(), "the repeated call must be executed");

        List<String> results = model.toolResultTexts();

        assertFalse(results.getFirst().contains("WARNING"),
                "the first call carries no warning, got: " + results.getFirst());
        String repeatedResult = results.getLast();
        assertTrue(repeatedResult.contains("WARNING"),
                "the repeated call must carry a warning in its tool result, got: " + repeatedResult);
        assertTrue(repeatedResult.contains("unchanged"),
                "the warning must say the result is unchanged, got: " + repeatedResult);
        assertTrue(repeatedResult.contains("value for a"),
                "the result itself must stay in the tool result, got: " + repeatedResult);
    }

    @Test
    void repeatAfterOtherCallsIsReportedInTheEngineLog() throws IOException {
        LookupTool tool = new LookupTool();
        ScriptedModel model = new ScriptedModel(
                toolCall("a", ""),
                toolCall("b", ""),
                toolCall("a", ""),
                answer("{\"answer\":\"ok\"}"));

        ch.qos.logback.classic.Logger logger =
                (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(ChatExecutor.class);

        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        Level previousLevel = logger.getLevel();
        logger.setLevel(Level.WARN);
        logger.addAppender(appender);

        MDC.put("taskId", "TestTask");

        try {
            run(tool, model);
        } finally {
            MDC.remove("taskId");
            logger.detachAppender(appender);
            logger.setLevel(previousLevel);
        }

        List<ILoggingEvent> warnings = appender.list.stream()
                .filter(event -> event.getFormattedMessage().contains("after other calls"))
                .toList();

        assertEquals(1, warnings.size(), "exactly one warning per executed non-consecutive repeat, got: " + warnings);
        assertEquals(Level.WARN, warnings.getFirst().getLevel());
        assertTrue(warnings.getFirst().getFormattedMessage().contains(TOOL_NAME),
                "the warning must name the tool, got: " + warnings.getFirst().getFormattedMessage());
    }

    @Test
    void alternatingCallsAreNeverBlocked() throws IOException {
        LookupTool tool = new LookupTool();
        ScriptedModel model = new ScriptedModel(
                toolCall("a", ""),
                toolCall("b", ""),
                toolCall("a", ""),
                toolCall("b", ""),
                answer("{\"answer\":\"ok\"}"));

        TaskStepOutcome outcome = run(tool, model);

        assertTrue(outcome.isAccepted(), "an alternating loop is not a consecutive repeat");
        assertEquals(4, tool.executions(), "every call of the alternating loop must be executed");
        long warnedCalls = model.toolResultTexts().stream()
                .filter(text -> text.startsWith("WARNING"))
                .distinct()
                .count();

        assertEquals(2, warnedCalls,
                "only the two repeated calls carry the warning, got: " + model.toolResultTexts());
    }

    @Test
    void repeatedCallRejectionIsRetriedInAFreshConversation() throws IOException {
        LookupTool tool = new LookupTool();
        Config config = config();
        ToolService toolService = toolService(tool);
        ScriptedModel model = new ScriptedModel(
                toolCall("a", ""),
                toolCall("a", ""),
                toolCall("a", ""),
                answer("{\"answer\":\"ok\"}"));
        RecordingCallback callback = new RecordingCallback();

        TaskStepRetrier retrier = new TaskStepRetrier(2, callback, "TestTask", null);

        TaskStepOutcome outcome = retrier.run((attemptNumber, repairHint) -> {
            ChatExecutionContext executionContext = context(config, toolService, model);
            executionContext.setAttemptNumber(attemptNumber);
            executionContext.setRepairHint(repairHint);

            return run(executionContext);
        });

        assertTrue(outcome.isAccepted(), "a fresh attempt that stops repeating the call must succeed");
        assertEquals(1, callback.retries.size(), "the blocked first attempt must be reported as a retry");
        assertTrue(callback.retries.getFirst().contains("repeated tool call in sequence"),
                "the retry report must name the reason, got: " + callback.retries.getFirst());
        assertEquals(2, tool.executions(), "one executed call per attempt before the block and the answer");
        assertTrue(model.lastUserMessage().contains("repeated tool call in sequence"),
                "the second attempt must be told the reason, got: " + model.lastUserMessage());
        assertTrue(model.lastUserMessage().contains(TOOL_NAME),
                "the repair hint must name the repeated tool, got: " + model.lastUserMessage());
        assertTrue(model.lastUserMessage().contains("Do not repeat that tool call"),
                "the repair hint must tell the model not to repeat the call, got: " + model.lastUserMessage());
    }
}
