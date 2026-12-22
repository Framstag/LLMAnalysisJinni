# Spec Delta

## ADDED Requirements

### Requirement: Verification uses the Maven version the build declares

The verification SHALL run with a Maven version that satisfies the minimum the build declares, and SHALL provision that version itself instead of using the Maven installation the runner image happens to carry.

#### Scenario: The run provisions a satisfying Maven

- **WHEN** a verification run starts
- **THEN** the Maven it uses satisfies the minimum the build declares, and it was provisioned by the run rather than read from the runner image

#### Scenario: A runner default below the minimum does not verify

- **WHEN** the Maven the run would otherwise use is older than the minimum the build declares
- **THEN** the run does not report a successful verification on that Maven

#### Scenario: The needed Maven cannot be provisioned

- **WHEN** the run cannot obtain the Maven version the build requires
- **THEN** the run fails and reports that it could not provision Maven, instead of falling back to another Maven
