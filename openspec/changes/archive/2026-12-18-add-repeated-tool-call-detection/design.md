# Design

## Context

See `proposal.md` for motivation. The tool-call loop lives in `ChatExecutor.executeMessages()`: after the initial model request it loops while the response carries tool execution requests, executes the round concurrently, appends results to the chat memory, and asks the model again. The loop is bounded by `maxToolRoundTrips` from the workspace config; a round beyond the bound is not executed and the attempt is rejected with `StepFailureReason.TOOL_ROUND_TRIPS_EXCEEDED`. `TaskStepRetrier` then spends the `retries` attempt budget, each attempt a fresh conversation carrying a repair hint built by `TaskStepFailure.repairHint()`.

All registered tools are deterministic within one run (filesystem, SBOM, Java reports, file statistics, history, anchor candidates; the Java report generation writes idempotent CSV files). An identical call therefore cannot produce a new result unless external state changed, and external state (the analysis JSON) changes only through other tool calls or model answers, i.e. only between rounds that differ.

## Goals / Non-Goals

**Goals:**

- Stop a model that repeats the same tool call directly in sequence before it burns the remaining tool rounds of the attempt.
- Let the existing retry mechanism turn the blocked attempt into a fresh conversation with a hint naming the repeated call.
- Keep legitimate repeats (same tool, different arguments; same call after other calls) working, while telling the model through the tool result that the result is unchanged.

**Non-Goals:**

- No new configuration option, CLI flag, or task YAML field.
- No detection of alternating loops (`A`, `B`, `A`, `B`) as a block; those stay bounded by `maxToolRoundTrips`.
- No token/context-window budget check.
- No change to the tool round bound or to the retry budget.

## Decisions

### Decision 1: Fingerprint = tool name + canonical arguments

The fingerprint is the tool name plus the arguments serialized with object keys sorted recursively and insignificant whitespace removed. A model that asks for the same call with keys in a different order is asking for the same call; a raw argument string comparison would miss that.

Alternative: compare raw argument strings. Rejected because model argument serialization is not stable.

### Decision 2: Consecutive means the immediately preceding round, not call order

Requests within one round execute concurrently, so there is no execution order inside a round. A call is a consecutive repeat when its fingerprint is in the fingerprint set of the immediately preceding round. A fingerprint repeated inside the same round is also blocked (no call ran in between), and the whole round is not executed.

Alternative: track the last executed fingerprint globally. Rejected because concurrent execution makes "last" undefined.

### Decision 3: A block rejects the attempt instead of answering the call

When a round repeats a call in sequence, the engine does not execute the round, writes the chat log, and returns a rejected `TaskStepOutcome` with a new `StepFailureReason.REPEATED_TOOL_CALL`. The reason text names the tool and a bounded excerpt of its arguments. `TaskStepRetrier` then treats it like any other rejected attempt: another attempt with a fresh conversation and a repair hint.

Alternative: return a tool result saying "do not repeat" and continue the loop. Rejected: the model is already stuck; a further model call in the same bloated conversation is what the context exhaustion is about, and it would still spend tool rounds. Rejecting reuses the existing fresh-session retry path.

### Decision 4: A non-consecutive repeat warns inside the tool result

A call whose fingerprint appeared earlier but not in the previous round is executed as usual. The tool result text handed back to the model is prefixed with a bounded warning that the same call was made earlier and its result is unchanged, and the engine logs one WARN record naming the tool. The result itself is not altered, so a model that relies on the result still gets it.

Alternative: warn only in the engine log. Rejected: the model never sees the log, so an alternating loop would never be nudged out of it.

### Decision 5: Repair hint names the blocked call

For `REPEATED_TOOL_CALL` the repair hint carries the standard reason line (`TaskStepFailure.repairHint()` already renders label + message) naming the tool and the bounded arguments, plus the instruction to produce the answer from the results already obtained instead of repeating the call. The fresh attempt has no chat memory, so a model that repeats the same prefix sequence will hit the block again; the hint is the only lever and costs nothing.

## Risks / Trade-offs

- [Alternating loop `A`, `B`, `A`, `B` never blocks] → bounded by `maxToolRoundTrips` as before; the tool-result warnings and engine log records make it visible in the transcript.
- [Fresh attempt repeats the same sequence and blocks again, spending `retries`] → the reason text and hint name the exact blocked call and instruct to answer from existing results; if still observed, a follow-up can carry a bounded digest of prior tool results in the hint.
- [A tool that mutates state observed by an identical call] → none exists today; all tools are read-only for analysis state and idempotent for generated report files. A future stateful tool would need a re-check of this decision.
- [Fingerprinting cost] → arguments are parsed and canonicalized once per requested call, negligible against a model call.

## Migration Plan

No data or configuration migration. Behaviour change applies to new runs. Rollback: revert the commit; no persisted state depends on the new reason.
