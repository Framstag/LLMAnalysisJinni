# Proposal

## Why

The task tool filter decides which tools a task may use, but nothing in the test suite pins that decision: every existing test builds `ToolFilter` with two empty lists, so filtering with a non-empty whitelist is untested. The filter itself is also wrong when a task sets both a whitelist and a blacklist: the blacklist pass adds every specification that does not match the blacklist regardless of the whitelist, which lets the whitelist bypass entirely, and a specification that satisfies both lists is added twice.

## What Changes

- Fix `ToolFilter.filter()` so a specification is kept when it matches the whitelist (or the whitelist is empty) and does not match the blacklist; a blacklist carves out of a whitelist. Each specification is kept at most once.
- Compile the whitelist and blacklist patterns once when the filter is built instead of on every match, and fail fast on an invalid pattern.
- Report an invalid whitelist or blacklist pattern as a task definition error when the task YAML is loaded, so a broken pattern does not first surface at request time.
- Add tests for the filter: a table of every whitelist/blacklist combination, full-match and regex behaviour, no duplicates, and invalid patterns.
- Add a test that the tool specifications a task's model request carries are exactly the filtered set, for a task with a non-empty whitelist.
- Document the filter's contract (whitelist keeps, blacklist carves out, regex full match) in the task YAML section of `AGENTS.md`.

## Capabilities

### New Capabilities

- `task-tool-selection`: which tools a task may use - the whitelist and blacklist filter contract, the filter's pattern validation, and the guarantee that a task's model request carries exactly the filtered tool specifications.

### Modified Capabilities

## Impact

- `src/main/java/com/framstag/llmaj/lc4j/ToolFilter.java`: filter semantics, pre-compiled patterns.
- Task definition loading (`src/main/java/com/framstag/llmaj/tasks/`): pattern validation with a task-level error.
- New tests under `src/test/java/com/framstag/llmaj/lc4j/` (filter table) and a `ChatExecutor` test asserting the request's tool specifications.
- `AGENTS.md`: task YAML rules name the filter contract.
- `analysis/software-architecture/tasks.yaml` is unchanged; no task sets both lists today.
