# Tasks

## 1. Per-attempt permitted tool set

- [ ] 1.1 Build the permitted executor map once per attempt in `ChatExecutor.createToolPolicy` from the filtered tool specifications and `ToolService.toolExecutors()`, carry it in `ToolPolicy`, and verify with a `ChatExecutor` test that the keys of the permitted map equal the names the request advertises for a task with a non-empty whitelist.

## 2. Refusal instead of execution

- [ ] 2.1 Resolve tool executors in `ChatExecutor.executeConcurrently` against the permitted map only, and verify with a new `ChatExecutorToolPermissionTest` that a registered-but-not-permitted tool is not executed (execution counter stays 0) while a call for a permitted tool in the same task is executed.
- [ ] 2.2 Answer a non-permitted call as a tool result naming the requested tool and the permitted tools, and verify the model receives that text and the step still completes with an accepted answer.

## 3. Reporting and the round bound

- [ ] 3.1 Emit a distinct report for a refused call naming the requested tool and that the task whitelist refused it, keep the unknown-name message distinct from it, and verify with a test that the two reports differ in text and that the refused case names the whitelist.
- [ ] 3.2 Verify with a test that a round of refused calls counts toward `maxToolRoundTrips` and that repeated refused calls beyond the bound reject the attempt with the bound as the reason.

## 4. Regression of the permitted path

- [ ] 4.1 Verify that an empty whitelist with no blacklist still executes every registered tool, and that a blacklist of `.*` refuses every call, in `ChatExecutorToolPermissionTest`.

## Workflow follow-up

- Apply `fix-tool-filter-whitelist` first; this change assumes the corrected filter.
- Archive the change after `mvn verify` and strict spec validation pass.
