# Tasks

## 1. Filter semantics

- [x] 1.1 Rewrite `lc4j/ToolFilter.filter()` as one predicate - keep a specification when the whitelist is empty or matches and the blacklist does not match - and verify with a new `ToolFilterTest` table that every whitelist/blacklist combination keeps the expected tools and adds each tool at most once.
- [x] 1.2 Compile the whitelist and blacklist patterns once in the `ToolFilter` constructor, expose a shared pattern validity check, and verify with a `ToolFilterTest` case that an invalid pattern is reported instead of matching nothing and that `filesystem` matches only a tool named `filesystem`, not `filesystem_get_all_files_in_dir`.

## 2. Load-time validation

- [x] 2.1 Add `validateToolFilterPatterns` to `tasks/TaskManager` and call it from `initializeTasks`, and verify with a `TaskManager` test that a task with the whitelist pattern `filesystem_(` fails loading with an error naming the task and the pattern, while a valid task list loads unchanged.

## 3. Request carries exactly the selected tools

- [x] 3.1 Compute the filtered tool specifications once per attempt in `ChatExecutor.createToolPolicy`, carry them in `ToolPolicy`, and pass them to the request parameters, and verify with a `ChatExecutor` test that a scripted model driven by a task with a non-empty whitelist receives tool specifications naming exactly the whitelisted tools in both the initial and the tool-round request.
- [x] 3.2 Verify that a task with an empty whitelist still sends the tools the blacklist does not remove, in a `ChatExecutor` test with a `toolBlacklist` of `.*` and one with an empty blacklist.

## 4. Documentation

- [x] 4.1 Document the filter contract in the task YAML section of `AGENTS.md` - whitelist keeps, blacklist carves out of the whitelist, patterns are full-match regular expressions, an invalid pattern fails task loading - and verify the section names all three rules.

## Workflow follow-up

- Archive the change after `mvn verify` and strict spec validation pass.
