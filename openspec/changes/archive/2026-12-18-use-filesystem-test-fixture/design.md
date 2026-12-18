# Design

## Context

See proposal.md - Why. `FileToolTest` currently points `AnalysisContext` at the repository root, scans `src/main/java/com/framstag/llmaj` and `src/test/java/com/framstag/llmaj`, and expects repository paths such as `pom.xml`, `Main.java` and `logback.xml`. Other tests in the same class already build their own trees in `@TempDir`.

## Goals / Non-Goals

**Goals:**

- Every `FileToolTest` that reaches the filesystem reads a fixture tree owned by the test.
- The fixture stays small and deterministic.

**Non-Goals:**

- Changing `FilesystemTool` or `FileIOTool` behavior.
- Changing `MatchingFilesInDirToolTest` or `FileIOToolTest`.

## Decisions

### Shared fixture per test in a `@TempDir` field

A `@TempDir Path projectRoot` field plus a `@BeforeEach` method writes a small tree:

```
pom.xml
README.md
src/main/java/com/framstag/llmaj/Main.java
src/main/java/com/framstag/llmaj/AnalysisContext.java
src/main/java/com/framstag/llmaj/nested/Nested.java
src/main/resources/logback.xml
src/test/java/com/framstag/llmaj/SiblingTest.java
src/test/java/com/framstag/llmaj/example/SampleTest.java
```

`AnalysisContext` and both tools are constructed per test from that root, and the expectations assert against the fixture paths. The nested directory keeps the non-recursive versus recursive behavior covered.

Alternative considered: a checked-in fixture directory under `src/test/resources`. The fixture needs no binary content and several tests already create files programmatically, so a temporary tree per test avoids path resolution against the repository root and keeps the tests self-contained.

### Visitor tests stay unit-level

The two `visitFileFailed` tests only check that the visitor returns `CONTINUE` and do not touch the filesystem; the directory visitor receives the fixture root instead of the working directory for consistency.

## Risks / Trade-offs

- [A tool path resolution behavior that depends on the working directory is no longer exercised] -> The tools resolve relative paths against `AnalysisContext.getProjectRoot()`, which is what the fixture sets; a real repository run still uses the same code path with a different root.
