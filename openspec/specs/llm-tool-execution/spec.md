# llm-tool-execution Specification

## Purpose
Defines how the engine's tool-call loop inside one task step answers tool calls it cannot carry out: which tool errors are returned to the model as a tool result, how a call for a tool that does not exist is answered, and how many tool-call rounds one attempt may spend.

## Requirements

### Requirement: A tool argument error is returned to the model

When the arguments of a tool call cannot be prepared for execution, the engine SHALL NOT end the step. It SHALL return a tool result that carries the error text, SHALL NOT execute the tool, and SHALL continue the step with a further model request so the model can correct the call.

#### Scenario: Argument cannot be coerced

- **WHEN** a tool call carries an argument that cannot be converted to the type the tool declares
- **THEN** the tool SHALL NOT be executed
- **AND** the model SHALL receive a tool result whose text is the argument error
- **AND** the step SHALL continue with a further model request
- **AND** the tool result SHALL appear in the chat log of that attempt

#### Scenario: Model corrects the call

- **WHEN** a tool call failed on its arguments and the model then calls the same tool with usable arguments
- **THEN** the tool SHALL be executed with those arguments
- **AND** the step SHALL continue normally

### Requirement: A tool execution error is returned to the model

When a tool raises while it is executed, the engine SHALL NOT end the step. It SHALL return a tool result that carries the error text and SHALL continue the step with a further model request.

#### Scenario: Tool raises

- **WHEN** an executed tool raises an error
- **THEN** the model SHALL receive a tool result that carries the error text
- **AND** the step SHALL continue with a further model request

### Requirement: A call for a tool that does not exist is answered

When the model requests a tool whose name no registered tool provides, the engine SHALL NOT end the step. It SHALL return a tool result that names the requested tool and the tools that exist, and the step SHALL continue with a further model request.

#### Scenario: Unknown tool name

- **WHEN** the model requests a tool name that does not exist
- **THEN** no tool SHALL be executed
- **AND** the model SHALL receive a tool result that names the requested name and the available tool names
- **AND** the step SHALL continue with a further model request

### Requirement: Tool rounds of one attempt are bounded

Within one step attempt the engine SHALL bound the number of tool-call rounds the model may request. When that bound is reached, the engine SHALL stop requesting tool executions for that attempt. The bound on the rounds SHALL NOT bound the messages that carry the task, and the engine SHALL keep those messages for the whole attempt.

#### Scenario: Model stays within the bound

- **WHEN** a model requests tool rounds not exceeding the bound
- **THEN** every requested round SHALL be executed and answered as usual
- **AND** the step SHALL not be affected by the bound

#### Scenario: Round beyond the bound

- **WHEN** a model requests a further tool round after the bound is reached
- **THEN** the engine SHALL not execute the tools of that round

#### Scenario: A long tool conversation keeps the task

- **WHEN** a step needs more tool rounds than the window of the conversation holds messages for
- **THEN** the messages that carry the task SHALL still be part of every request the model is asked with
- **AND** the model SHALL NOT be left without the task it was given

#### Scenario: The window does not start with a result the model cannot place

- **WHEN** the conversation of an attempt is cut down to the messages that fit
- **THEN** the cut SHALL NOT leave a tool result as the first message
- **AND** every tool result in the conversation SHALL be preceded by the message that asked for it

### Requirement: The tool round bound is configurable

The bound SHALL be read from the workspace configuration as `maxToolRoundTrips`, an integer with a default of 10 and a minimum of 1. It SHALL be settable in `config.json` and SHALL have no command line option.

#### Scenario: Default applies

- **WHEN** `config.json` does not set `maxToolRoundTrips`
- **THEN** the bound SHALL be 10

#### Scenario: Configured value applies

- **WHEN** `config.json` sets `maxToolRoundTrips` to a value of at least 1
- **THEN** the bound SHALL be that value

#### Scenario: Value below the minimum

- **WHEN** `config.json` sets `maxToolRoundTrips` to a value below 1
- **THEN** loading the workspace configuration SHALL fail as a configuration error

### Requirement: Exceeding the tool round bound rejects the step

A step attempt that reaches the tool round bound without an acceptable answer SHALL end as a rejected step attempt, with a failure reason that names the bound. The attempt SHALL store no response property, and the step SHALL be treated like any other rejected attempt of that step. The reason SHALL name the tools the model asked for, so that a step that reached the bound because the model asked for too much is recognisable as such.

#### Scenario: Rejected and retried

- **WHEN** an attempt reaches the tool round bound
- **AND** further attempts of that step are available
- **THEN** the attempt SHALL be rejected with a reason naming the bound
- **AND** the next attempt SHALL start a fresh conversation and be told that reason

#### Scenario: Budget exhausted

- **WHEN** every attempt of a step reaches the tool round bound
- **THEN** the task SHALL be marked failed
- **AND** no response property SHALL be written for that step
- **AND** the tasks that depend on the failed task's tags SHALL not run in that run

#### Scenario: The reason names what the model asked for

- **WHEN** an attempt reaches the tool round bound
- **THEN** the reason reported for that attempt SHALL name the tools the model asked for
- **AND** it SHALL name how often the model asked for them

#### Scenario: A step that asked for one file after another is recognisable

- **WHEN** a step reached the bound by asking for the existence of one file after another
- **THEN** the reason reported for that attempt SHALL name the tool it asked for

### Requirement: Tool error recoveries are reported

The engine SHALL report a tool argument error or a tool execution error that was returned to the model, and SHALL report a step rejected for exceeding the tool round bound, naming the tool where one is involved and the reason for the rejection.

#### Scenario: Argument error reported

- **WHEN** an argument error is returned to the model as a tool result
- **THEN** the engine SHALL record a report that names the tool and that the model was asked to correct the call

#### Scenario: Bound rejection reported

- **WHEN** a step attempt is rejected for exceeding the tool round bound
- **THEN** the engine SHALL record a report that names the bound
- **AND** the rejection SHALL be reported through the channels that report rejected attempts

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

### Requirement: A tool call repeated directly in sequence is blocked

Within one step attempt, when the model requests a tool call with the same tool name and equivalent arguments as a call of the immediately preceding tool round, the engine SHALL NOT execute that call and SHALL end the attempt as rejected, with a reason naming the repeated tool call. The rule SHALL be fixed behaviour and SHALL NOT be configurable.

#### Scenario: Consecutive identical call is blocked

- **WHEN** one tool round requests a tool with certain arguments
- **AND** the next tool round requests the same tool with the same arguments
- **THEN** the repeated call SHALL NOT be executed
- **AND** the attempt SHALL end as rejected with a reason naming the repeated call

#### Scenario: Same tool with different arguments stays allowed

- **WHEN** one tool round requests a tool with certain arguments
- **AND** the next tool round requests the same tool with different arguments
- **THEN** the call SHALL be executed
- **AND** the attempt SHALL continue normally

#### Scenario: Equivalent arguments count as the same call

- **WHEN** the arguments of two consecutive calls of one tool differ only in object key order or whitespace
- **THEN** the second call SHALL be treated as the same call and blocked

#### Scenario: Duplicate call within one round is blocked

- **WHEN** a single tool round requests the same tool with the same arguments more than once
- **THEN** the round SHALL NOT be executed
- **AND** the attempt SHALL end as rejected with a reason naming the repeated call

#### Scenario: Blocked attempt keeps its chat log

- **WHEN** an attempt is rejected for a repeated call
- **THEN** the conversation of that attempt SHALL be written to the chat log of that attempt

### Requirement: A tool call repeated after other calls is answered with a warning

Within one step attempt, when the model requests a call whose tool name and arguments match a call made earlier in the attempt but the match is not in the immediately preceding tool round, the engine SHALL execute the call as usual and SHALL NOT reject the attempt. The tool result returned to the model SHALL carry a warning that the same call was made earlier and that its result is unchanged.

#### Scenario: Repeat after other calls is executed with warning

- **WHEN** an earlier tool round requested a tool with certain arguments
- **AND** at least one other tool round ran in between
- **AND** a later tool round requests the same tool with the same arguments
- **THEN** the call SHALL be executed
- **AND** the tool result text returned to the model SHALL carry the warning that the call was made earlier and its result is unchanged

#### Scenario: Alternating calls are never blocked

- **WHEN** the model alternates between two tool calls for several rounds
- **THEN** each call SHALL be executed and answered with the warning for its non-consecutive repeat
- **AND** the attempt SHALL NOT be rejected for a repeated call

#### Scenario: Warning is reported in the engine log

- **WHEN** a tool call is executed as a non-consecutive repeat
- **THEN** the engine SHALL record a warning that names the tool

### Requirement: A blocked repeated call is reported

When an attempt is rejected for a tool call repeated directly in sequence, the engine SHALL record a report naming the repeated tool and the reason for the rejection, through the channels that report rejected attempts.

#### Scenario: Blocked call reported

- **WHEN** an attempt is rejected for a repeated call
- **THEN** the rejection SHALL be reported naming the repeated tool
- **AND** the report SHALL state that the call was repeated in sequence
