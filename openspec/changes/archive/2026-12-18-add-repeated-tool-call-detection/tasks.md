# Tasks

## 1. Failure reason and detection core

- [x] 1.1 Add `REPEATED_TOOL_CALL` with a label such as `repeated tool call in sequence` to `StepFailureReason` and verify with a unit test that the label is used in `TaskStepFailure.displayMessage()` and `repairHint()`
- [x] 1.2 Add a deterministic tool-call fingerprint helper (tool name plus arguments canonicalized with recursively sorted object keys and stripped insignificant whitespace) and verify with unit tests that key order and whitespace do not change the fingerprint while different arguments do
- [x] 1.3 Extend `TaskStepFailure.repairHint()` for the repeated-call reason with the instruction not to repeat the call and to answer from the results already obtained, keeping the bounded hint length, and verify with a unit test on the rendered hint and its bound

## 2. Tool loop in `ChatExecutor`

- [x] 2.1 Track the fingerprints of the previous tool round and of all seen rounds per attempt in `ChatExecutor.executeMessages()` and verify with a unit test that a call repeated in the next round is blocked before execution
- [x] 2.2 Block the round when a fingerprint repeats within the same round and verify with a unit test that the round's calls are not executed and the attempt is rejected
- [x] 2.3 On a direct-sequence repeat, write the attempt's chat log and return a rejected outcome with `REPEATED_TOOL_CALL` naming the tool and a bounded argument excerpt; verify with a unit test that the chat log file of the attempt is written and the outcome carries the reason
- [x] 2.4 Execute a non-consecutive repeat as usual and prefix the tool result text returned to the model with the bounded warning that the call was made earlier and its result is unchanged; verify with a unit test that the model receives the warning in the tool result while the attempt continues
- [x] 2.5 Log one WARN record naming the tool for each executed non-consecutive repeat and verify with a unit test that the engine log contains the warning
- [x] 2.6 Verify with tests that same tool with different arguments consecutive, and alternating calls `A`, `B`, `A`, `B`, are never blocked

## 3. Retry integration

- [x] 3.1 Verify with a test that an attempt rejected with `REPEATED_TOOL_CALL` is retried in a fresh conversation within the existing `retries` budget and that the repair hint names the repeated call
- [x] 3.2 Verify with a test that the retry reporting (display line, engine WARN, attempt count) covers the repeated-call rejection without additional changes, adjusting `TaskStepRetrier`/reporting only if the test shows a gap

## 4. Documentation

- [x] 4.1 Document the repeated-call block and the non-consecutive warning in `README.md` (tool execution section) and verify the wording matches the implemented behaviour and tests
- [x] 4.2 Update the LLM execution section of `AGENTS.md` with the repeated-tool-call rule and verify the wording matches the implemented behaviour and tests

## Workflow follow-up

- Archive the change after the project's review requirements are satisfied.
- Verify the archived result.
