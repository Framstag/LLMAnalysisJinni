# Design

## Context

See proposal.md - Why. The relevant shape of `lc4j/ChatExecutor`:

- `createToolPolicy(executionContext)` builds a `ToolPolicy` record per attempt: executor, error handlers, round bound, and `availableToolNames` derived from the task-filtered tool specifications.
- `executeConcurrently(toolRequests, toolExecutors, invocationContext, policy)` receives `executionContext.getToolService().toolExecutors()` - the registry of every registered tool, built-ins plus MCP tools - and executes on a name hit, answering `answerUnknownToolName(...)` only on a miss.
- `ToolServiceFactory` builds one `ToolService` per run, shared across tasks and loop workers, so per-task filtering cannot live in the service.

## Goals / Non-Goals

**Goals:**
- One permitted set per attempt governs both what is advertised and what may execute.
- A refusal is a tool result, not a step failure; the step's attempt budget and the round bound decide what follows.
- The refusal is visible in the engine log and distinguishable from the unknown-name answer.

**Non-Goals:**
- Changing the filter's selection rule (that is `fix-tool-filter-whitelist`; this change assumes the corrected filter).
- Filtering at the tool implementation level, inside `FileIOTool` and friends.
- Per-task MCP server connection handling.
- Changing the wording or the bound handling of the unknown-name answer.

## Decisions

**Resolve the permitted executors once per attempt.** `createToolPolicy` computes the filtered specifications and builds a `Map<String, ToolExecutor>` restricted to those names from `ToolService.toolExecutors()`. `ToolPolicy` carries that map, and the loop resolves against it. Alternative: re-filter `toolExecutors()` inside `executeConcurrently` - rejected, it would re-derive a per-attempt truth on every round and could drift from the request parameters.

**The refusal is a tool result with the permitted names.** A call for a name in `toolExecutors()` but not in the permitted map takes the same continuation as an unknown name: the runnable is answered with a message naming the requested tool and the permitted tools, and the step continues. Alternative: reject the attempt - rejected, it ends a step over a mistake the model can correct, which the existing unknown-name behaviour deliberately avoids.

**Distinguish refusal from unknown in one method.** `answerUnavailableToolName(toolRequest, policy, refused)` produces the two messages, so the wording differs in one clause ("is not permitted for this task" versus "is no such tool") and the log record names the whitelist. Alternative: two separate methods - rejected, the shared construction of the permitted-name list would be duplicated.

**The bound needs no change.** `toolRounds` is incremented before execution for every round regardless of the call's outcome, so a round of refused calls already counts. The design adds no counter and the spec states the consequence explicitly so a later change cannot make a refused round free.

**Tests drive the existing scripted-model harness.** A new `ChatExecutorToolPermissionTest` mirrors `ChatExecutorToolErrorTest`: a scripted model, a `ToolService` with two tool instances, a task filter that whitelists one of them, and assertions on the executed-tool counter, the tool result text the model received, and the recorded report.

## Risks / Trade-offs

- [A tool permitted but absent from the registry is silently non-executable] -> The step gets a refusal naming the permitted tools; a whitelist that permits nothing registered is visible in the advertisement and in the first refusal.
- [MCP tool names arrive from the server and may not match a whitelist written for built-ins] -> Unchanged by this design: such a task was already sent the filtered specifications and the model was never offered the MCP tool; it now also cannot call it by guessing.
- [The permitted executor map costs one lookup per call] -> Negligible next to a model round; the map is built once per attempt.
