# Proposal

## Why

A task's tool whitelist only decides which tool specifications its model request advertises. The tool loop executes any tool call whose name the shared tool registry knows, regardless of the task's whitelist, so a model that names a tool outside its whitelist gets that tool executed. A user of the application reported exactly this.

## What Changes

- A tool call whose name the task's whitelist and blacklist do not permit SHALL NOT be executed, even when the tool exists in the tool registry.
- Such a call SHALL be answered as a tool result that names the requested tool and the tools permitted for the task, and the step SHALL continue with a further model request so the model can correct the call, in the same shape as the answer to a tool name that does not exist.
- The permitted tool set and the permitted executors are resolved once per attempt from the task filter, so the advertised tools and the executable tools cannot disagree.
- A call for a tool that is permitted but not executable, and a call for a tool that is not permitted, SHALL be reported distinctly so the engine log names which rule refused the call.
- The round a non-permitted call spends SHALL count toward `maxToolRoundTrips` like any other tool round.

## Capabilities

### New Capabilities

### Modified Capabilities

- `llm-tool-execution`: adds the requirement that a call for a tool outside the task's whitelist is refused and answered instead of executed, and that the refusal is reported.

## Impact

- `src/main/java/com/framstag/llmaj/lc4j/ChatExecutor.java`: the tool-call loop resolves executors from the filtered permitted set instead of the shared registry, and distinguishes a non-permitted name from an unknown name in the log and the report.
- `src/main/java/com/framstag/llmaj/lc4j/ChatExecutionContext.java`: unchanged; the filter stays per-step.
- New tests under `src/test/java/com/framstag/llmaj/lc4j/`: a permitted tool runs, a registered-but-not-permitted tool does not run and is answered.
- `openspec/specs/llm-tool-execution/spec.md` gains the requirement after archive.
