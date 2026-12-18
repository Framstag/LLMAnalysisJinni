# Spec Delta

## MODIFIED Requirements

### Requirement: Outcomes that earn another attempt

A step SHALL be attempted again when the model returned no response text, when the response carries no locatable JSON payload, when the located payload does not parse, when the payload violates the declared response schema, when the model call raised a retriable error such as a timeout, a rate limit or an internal server error, or when the attempt was rejected for a tool call repeated directly in sequence.

#### Scenario: Model returned no response text
- **WHEN** the model's answer carries no text at all
- **THEN** the step SHALL be attempted again

#### Scenario: Response carries no payload
- **WHEN** the model answered with text that contains no locatable JSON payload
- **THEN** the step SHALL be attempted again

#### Scenario: Located payload does not parse
- **WHEN** a JSON payload was located in the response but does not parse
- **THEN** the step SHALL be attempted again

#### Scenario: Payload violates the response schema
- **WHEN** the model returned a parsable payload that violates the declared response schema
- **THEN** the step SHALL be attempted again

#### Scenario: Retriable model error
- **WHEN** the model call raised a retriable error
- **THEN** the step SHALL be attempted again

#### Scenario: Tool call repeated directly in sequence
- **WHEN** the attempt was rejected because the model requested the same tool call in two consecutive tool rounds
- **THEN** the step SHALL be attempted again in a fresh conversation
- **AND** the repair hint SHALL name the tool call that was repeated
