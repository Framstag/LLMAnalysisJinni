# task-tool-selection Specification

## Purpose

Defines which tools a task may use: how a task's whitelist and blacklist select the tool specifications of that task, how the patterns are validated, and that a task's model request carries exactly the selected set.

## Requirements

### Requirement: The whitelist selects the tools of a task

An empty whitelist SHALL permit every registered tool. A non-empty whitelist SHALL permit exactly the tools whose names match one of its patterns. A pattern SHALL be a regular expression matched against the whole tool name.

#### Scenario: Whitelist names a single tool
- **WHEN** a task whitelists `filesystem_get_all_files_in_dir`
- **THEN** that tool SHALL be permitted for the task
- **AND** every other registered tool SHALL NOT be permitted

#### Scenario: Whitelist uses a pattern
- **WHEN** a task whitelists `filesystem_.*`
- **THEN** every tool whose name starts with `filesystem_` SHALL be permitted
- **AND** a tool whose name is `fileio_read_file` SHALL NOT be permitted

#### Scenario: A pattern matches the whole name only
- **WHEN** a task whitelists `filesystem`
- **THEN** no tool SHALL be permitted
- **AND** the tool `filesystem_get_all_files_in_dir` SHALL NOT be permitted by that pattern

#### Scenario: Empty whitelist permits every tool
- **WHEN** a task declares no whitelist
- **THEN** every registered tool SHALL be permitted for the task

### Requirement: The blacklist carves out of the whitelist

A tool SHALL be permitted only when the whitelist permits it and the blacklist does not match it. A tool whose name matches a blacklist pattern SHALL NOT be permitted, whether or not the whitelist matches it.

#### Scenario: Blacklist alone denies all tools
- **WHEN** a task is not whitelisted and blacklists `.*`
- **THEN** no tool SHALL be permitted for the task

#### Scenario: Blacklist removes a tool the whitelist permits
- **WHEN** a task whitelists `filesystem_.*` and blacklists `filesystem_delete_.*`
- **THEN** `filesystem_delete_file` SHALL NOT be permitted
- **AND** `filesystem_get_all_files_in_dir` SHALL be permitted

#### Scenario: Blacklist does not grant a tool
- **WHEN** a task whitelists `sbom_.*` and blacklists `filesystem_.*`
- **THEN** `fileio_read_file` SHALL NOT be permitted even though no blacklist pattern matches it

#### Scenario: Both lists match one tool
- **WHEN** a task whitelists `filesystem_.*` and blacklists `filesystem_get_all_files_in_dir`
- **THEN** that tool SHALL NOT be permitted

### Requirement: A selected tool is kept at most once

The tools a task is permitted SHALL contain each tool name at most once, for every combination of whitelist and blacklist patterns.

#### Scenario: A tool matches the whitelist and no blacklist pattern
- **WHEN** a task sets a whitelist and a blacklist and a tool matches the whitelist and no blacklist pattern
- **THEN** that tool SHALL appear exactly once in the permitted tools

#### Scenario: Several whitelist patterns match one tool
- **WHEN** two whitelist patterns both match one tool name
- **THEN** that tool SHALL appear exactly once in the permitted tools

### Requirement: A task request carries exactly the selected tools

The tool specifications of every model request of a step SHALL be exactly the tools the task's whitelist and blacklist permit. A tool the filter rejects SHALL NOT appear in any request the step sends to the model.

#### Scenario: Whitelisted task asks the model
- **WHEN** a task with a non-empty whitelist sends a model request
- **THEN** the request SHALL carry the specifications of the whitelisted tools
- **AND** it SHALL carry no specification of a tool that is not whitelisted
- **AND** the tool round of the step SHALL carry the same set

#### Scenario: A task with an empty whitelist asks the model
- **WHEN** a task with an empty whitelist sends a model request
- **THEN** the request SHALL carry the registered tools the blacklist does not remove

### Requirement: An invalid filter pattern is rejected with the task definition

A whitelist or blacklist pattern that is not a valid regular expression SHALL be reported as a task definition error when the task definitions are loaded, naming the task and the pattern. The task SHALL NOT run with an unusable pattern.

#### Scenario: Invalid whitelist pattern
- **WHEN** a task whitelists `filesystem_(`
- **THEN** loading the task definitions SHALL fail with an error that names the task and the pattern
- **AND** the analysis SHALL NOT start

#### Scenario: Valid patterns load
- **WHEN** every whitelist and blacklist pattern of every task is a valid regular expression
- **THEN** the task definitions SHALL load as before
