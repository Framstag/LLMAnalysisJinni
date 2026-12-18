# Proposal

## Why

`FileToolTest` runs against the repository itself: it hardcodes the files under `src/test/java/com/framstag/llmaj` and expects `pom.xml`, `Main.java` and `logback.xml` at their current paths. Adding, renaming or moving a file in the project breaks tests of the filesystem tools even though the tools work correctly, and a fork with a different file layout cannot run them.

## What Changes

- Build a small deterministic project tree in a JUnit `@TempDir` for each `FileToolTest` and point the `AnalysisContext` at it.
- Assert the filesystem tool results against that fixture instead of the repository's files.
- Remove the repository-root coupling from the `FileToolTest` documentation.

## Capabilities

### New Capabilities

- `filesystem-test-fixture`: the filesystem tool unit tests run against an isolated project tree in a temporary directory, so project files do not affect their expectations.

### Modified Capabilities

## Impact

- `src/test/java/com/framstag/llmaj/tools/filesystem/FileToolTest.java` only; no production code changes.
