# Spec Delta

## ADDED Requirements

### Requirement: A call for a tool outside the task whitelist is answered

When the model requests a tool that is registered but not permitted by the task's whitelist and blacklist, the engine SHALL NOT execute the tool. It SHALL return a tool result that names the requested tool and the tools permitted for the task, and the step SHALL continue with a further model request so the model can correct the call.

#### Scenario: Model calls a registered tool outside the whitelist

- **WHEN** a task whitelists `filesystem_get_all_files_in_dir`
- **AND** the model requests `fileio_read_file`
- **THEN** the tool SHALL NOT be executed
- **AND** the tool result SHALL name `fileio_read_file` and the tools permitted for the task
- **AND** the step SHALL continue with a further model request

#### Scenario: Model calls a registered tool the blacklist removes

- **WHEN** a task whitelists `filesystem_.*` and blacklists `filesystem_delete_.*`
- **AND** the model requests `filesystem_delete_file`
- **THEN** the tool SHALL NOT be executed
- **AND** the model SHALL receive a tool result naming it and the permitted tools

#### Scenario: Model corrects the call to a permitted tool

- **WHEN** a call for a non-permitted tool was answered and the model then calls a permitted tool
- **THEN** the permitted tool SHALL be executed
- **AND** the step SHALL continue normally

#### Scenario: Permitted tools are unaffected

- **WHEN** the model requests a tool the task permits
- **THEN** that tool SHALL be executed as before

### Requirement: A non-permitted tool call spends a tool round

A tool round whose calls are all refused because they are not permitted SHALL count toward the bound on the tool-call rounds of an attempt like any other round, and a model that keeps asking for non-permitted tools SHALL be rejected when the bound is reached.

#### Scenario: A refused call counts

- **WHEN** a model asks for a non-permitted tool
- **THEN** the round SHALL count toward the bound on the tool-call rounds of the attempt

#### Scenario: Repeated refused calls reach the bound

- **WHEN** a model keeps asking for non-permitted tools until the bound is reached
- **THEN** the attempt SHALL be rejected with the bound as its reason
- **AND** every refused call SHALL have been answered with the permitted tool names

### Requirement: A refused tool call is reported

The engine SHALL report a tool call it refused because the task does not permit the tool, naming the requested tool and that the task whitelist refused it, so the log distinguishes a refusal from a tool that does not exist and from a tool that failed.

#### Scenario: Refused call reported

- **WHEN** a tool call is refused because the task does not permit the tool
- **THEN** the engine SHALL record a report that names the requested tool
- **AND** it SHALL state that the task does not permit that tool

#### Scenario: Unknown name and refused name are distinguishable

- **WHEN** one attempt asks for a tool name no registered tool provides and another asks for a registered tool outside the whitelist
- **THEN** the reports of the two SHALL be distinguishable by their text

### Requirement: The executable tools match the advertised tools

The tools a step may execute SHALL be exactly the tools its requests advertise: a tool specification the step does not send to the model SHALL have no executor for that step.

#### Scenario: Advertised and executable sets agree

- **WHEN** a step with a non-empty whitelist sends model requests and executes the tools of an answer
- **THEN** the tools it may execute SHALL be exactly the tools its requests carry
- **AND** no tool outside the whitelist SHALL be executable in that step
