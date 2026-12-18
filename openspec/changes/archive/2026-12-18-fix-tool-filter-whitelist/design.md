# Design

## Context

See proposal.md - Why. Two pieces of existing structure shape the approach:

- `lc4j/ToolFilter` is a value object built per step from `TaskDefinition.getToolWhitelist()` / `getToolBlacklist()` in `cli/AnalyseCmd` (loop and non-loop path). It is consulted in two places in `lc4j/ChatExecutor`: once in `createToolPolicy` (to derive `availableToolNames` for the unknown-tool message) and once per chat request parameter set (`createInitialChatRequestParameters`, via `createIntermediateChatRequestParameters`).
- Task YAML validation lives in private static `validate*` methods of `tasks/TaskManager`, called from `initializeTasks(...)`; a failing validation logs and aborts the run.

## Goals / Non-Goals

**Goals:**
- One place states the selection rule; both the request specifications and the advertised names come from the same filtered list.
- Filter patterns are validated once, at load time, not on the first model request.
- The filter is covered by tests independent of the chat executor.

**Non-Goals:**
- Executing only permitted tools (that is the separate change `enforce-tool-whitelist-at-execution`).
- Changing which tools `ToolFactory` registers, or the MCP tool registration path.
- Changing the unknown-tool message wording.

## Decisions

**Filter as one predicate, not two passes.** The current two-pass loop is what makes a blacklist entry grant an unwhitelisted tool. The new body evaluates `(whitelist.isEmpty() || whitelistMatches(name)) && !blacklistMatches(name)` per specification and adds it once. Alternative: keep two passes and subtract the duplicate afterwards - rejected, it hides the rule.

**Patterns compiled in the constructor.** `String.matches` recompiles per call and cannot report an invalid pattern at load time. Pre-compiling `List<Pattern>` makes the pattern validity a construction-time condition. Alternative: keep `String.matches` and add a separate pre-check in the loader - rejected, two code paths for one rule.

**Invalid pattern fails in `TaskManager.initializeTasks`.** A new `validateToolFilterPatterns` runs with the other validators, so a broken pattern is a task definition error with the task id and the pattern in the message, and the analysis does not start. Alternative: validate when `ToolFilter` is constructed - rejected, that is after the run has begun and after earlier tasks may have spent tokens. To keep the check reachable from the loader without duplicating the compile, `ToolFilter` exposes a static `isValidPattern(String)` (or the check compiles via `Pattern.compile` in a helper the loader and the filter share).

**Filtered list computed once per attempt.** `ChatExecutor` already builds a `ToolPolicy` per attempt; the filtered `List<ToolSpecification>` moves into that record, so the request parameters and the advertised names cannot disagree and the filter runs once instead of once per request. `createInitialChatRequestParameters` then receives the specification list instead of reaching into the context.

**Tests: filter table plus a request assertion.** A `ToolFilterTest` table covers every whitelist/blacklist combination plus full-match, regex and duplicates. The request assertion lives in a `ChatExecutor` test that drives a scripted model with a task that has a non-empty whitelist and asserts the `ChatRequest`'s tool specifications name exactly the whitelisted tools.

## Risks / Trade-offs

- [A task with a typo in a pattern now stops the whole run instead of permitting fewer tools] -> It previously permitted tools silently, which is the defect being fixed; the error names task and pattern so the fix is one edit.
- [Regex full match differs from what an author may expect from a prefix pattern] -> Documented in `AGENTS.md` task YAML rules and pinned by a scenario.
- [Filtering once per attempt changes nothing for `availableToolNames`] -> Both values come from the same list, so the unknown-tool message stays as it was, only now consistent with the request.
