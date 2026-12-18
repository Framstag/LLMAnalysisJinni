# Tasks

## 1. Fixture

- [x] 1.1 Create the temporary project tree in `FileToolTest` with a `@TempDir` field and point `AnalysisContext` at it; verify `mvn -B -Dtest=FileToolTest test` is green

## 2. Expectations

- [x] 2.1 Replace the repository-based expectations of `GetAllFilesInDirWithoutSubdir`, `GetAllFilesInDirWithSubdir`, the `fileExists`, `find*`, `readExistingFile`, `countFiles*` and `getFileCount*` tests with expectations against the fixture; verify `mvn -B -Dtest=FileToolTest test` reports 24 passing tests

## 3. Integration verification

- [x] 3.1 Run `mvn -B clean verify` and verify the full build gate is green
