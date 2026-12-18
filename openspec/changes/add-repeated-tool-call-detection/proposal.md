# Proposal

## Why

A model that runs out of context or gets stuck in a tool loop calls the same tool with the same arguments over and over. Today only the global `maxToolRoundTrips` bound and the per-step `retries` budget stop such a step, so a looping model spends every tool round of every attempt on calls that cannot yield a new result.

## What Changes

- The engine recognises a tool call it already executed in the previous tool round of the same attempt (same tool name and same arguments) and blocks it.
- A blocked call is not executed; the attempt ends as rejected with a failure reason naming the repeated call, and the existing retry mechanism starts a fresh conversation with a repair hint naming the reason.
- A repeat of a call that ran earlier in the attempt with other calls in between is NOT blocked: it is executed as usual, and the tool result text carries a warning that the same call was made before and its result is unchanged.
- The warning is also reported through the engine log.
- No configuration option is added; the rule is fixed behaviour of the tool loop.

## Capabilities

### New Capabilities

(none)

### Modified Capabilities

- `llm-tool-execution`: a tool call repeated directly in sequence is blocked and rejects the attempt; a non-consecutive repeat warns inside the tool result.
- `llm-response-retry`: outcomes that earn another attempt include an attempt rejected for a repeated tool call, and the repair hint names the blocked call.

## Impact

- `src/main/java/com/framstag/llmaj/lc4j/ChatExecutor.java`: tool-call fingerprinting and the block/warn decision in `executeMessages`.
- `src/main/java/com/framstag/llmaj/lc4j/StepFailureReason.java`: new reason for the blocked attempt.
- `src/main/java/com/framstag/llmaj/lc4j/TaskStepFailure.java`: repair hint wording for the new reason.
- Tests for the tool loop and the retry reporting.
- Documentation (`README.md`, `AGENTS.md`) describing the detection.
- No new configuration key, no new dependency, no CLI change.
