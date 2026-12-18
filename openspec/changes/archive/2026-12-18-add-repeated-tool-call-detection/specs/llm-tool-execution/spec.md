# Spec Delta

## ADDED Requirements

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
