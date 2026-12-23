# dependency-version-management Specification

## Purpose

Declares how the build chooses the versions of its dependencies and of its own build plugins, so that the versions are current, consistent across an artifact family, and independent of the Maven installation that runs the build.

## Requirements

### Requirement: An artifact family shares one version

The build SHALL take the version of every artifact of a managed family from that family's BOM: the LangChain4j artifacts from the LangChain4j BOM, the Jackson 2 artifacts from the Jackson 2 BOM and the Jackson 3 artifacts from the Jackson 3 BOM. A single build SHALL NOT resolve two versions of one artifact family.

#### Scenario: One version per family in a build

- **WHEN** the dependency tree of the build is inspected
- **THEN** every LangChain4j artifact resolves to the version the LangChain4j BOM declares, every Jackson 2 artifact to the version the Jackson 2 BOM declares, and every Jackson 3 artifact to the version the Jackson 3 BOM declares

#### Scenario: A dependency's own family version does not move the build's

- **WHEN** a dependency declares a version of an artifact family that the build manages
- **THEN** the build resolves that family at the version the build's own BOM import declares, not at the version the dependency declares

#### Scenario: A family version moves in one place

- **WHEN** the version of an artifact family is to be changed
- **THEN** the version is changed in the BOM import alone, and no per-artifact version for that family is edited

#### Scenario: A family cannot be assembled from mixed versions

- **WHEN** a stable module and a beta module of one family are both used
- **THEN** both resolve to the versions their BOM pairs, so the pairing the release prescribes holds in the build

### Requirement: Every build plugin declares its version

The build SHALL declare a version for every plugin it runs, including the plugins that run the tests and the packaged-artefact verification. The build SHALL NOT rely on a plugin version the installed Maven maps to a lifecycle phase.

#### Scenario: The declared plugin versions are the ones used

- **WHEN** the effective build of the project is inspected
- **THEN** every plugin of the build shows the version the build declares

#### Scenario: A plugin version does not come from the Maven default

- **WHEN** the build runs on a Maven installation with a different default version for a lifecycle plugin
- **THEN** the build still runs the version the build declares

### Requirement: The build declares the Maven version it needs

The build SHALL declare the minimum Maven version it supports and SHALL fail a build that runs on an older Maven, naming the version it found. The declared minimum SHALL be 3.10 until the build requires otherwise.

#### Scenario: An older Maven fails the build

- **WHEN** the build is run with a Maven older than the declared minimum
- **THEN** the build fails and reports the Maven version it found and the version it requires

#### Scenario: A supported Maven builds

- **WHEN** the build is run with a Maven version equal to or newer than the declared minimum
- **THEN** the build does not fail on the Maven version check

#### Scenario: The declared minimum appears in every environment

- **WHEN** the Maven tool the development toolchain installs is inspected
- **THEN** it is a version that satisfies the minimum the build declares
