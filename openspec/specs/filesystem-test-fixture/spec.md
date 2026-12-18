# filesystem-test-fixture Specification

## Purpose

Keeps the filesystem tool unit tests independent of the repository's own file layout by running them against an isolated project tree in a temporary directory.

## Requirements

### Requirement: Filesystem tool tests run against an isolated project tree

The filesystem tool unit tests SHALL create the project tree they scan in a temporary directory, so that the tests do not depend on files of the repository itself.

#### Scenario: Tests run with a different repository layout

- **WHEN** the filesystem tool unit tests run and the repository holds a different set of files or directories
- **THEN** the tests pass without modification

#### Scenario: The tool scans only the fixture

- **WHEN** a filesystem tool scans the project root in a test
- **THEN** the result contains only the files and directories the fixture created

### Requirement: Filesystem test expectations describe the fixture

The expected file listings and counts of the filesystem tool unit tests SHALL describe the temporary fixture and not the current repository.

#### Scenario: A project file is added or renamed

- **WHEN** a file is added or renamed in the repository
- **THEN** no filesystem tool test expectation has to change

#### Scenario: A tool result changes

- **WHEN** a filesystem tool returns a different file listing or count for the fixture
- **THEN** the corresponding test fails
