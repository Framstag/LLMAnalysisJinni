package com.framstag.llmaj.tools.filesystem;

import com.framstag.llmaj.AnalysisContext;
import com.framstag.llmaj.tools.file.FileIOTool;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The tests run against an isolated project tree in a temporary directory, not against the repository
 * itself, so that files added or renamed in the project do not break them.
 */
public class FileToolTest {

    private AnalysisContext context;
    private FilesystemTool filesystemTool;
    private FileIOTool fileIOTool;

    @TempDir
    Path projectRoot;

    @BeforeEach
    void initializeContext() throws IOException {
        writeFile("pom.xml", "<project/>\n");
        writeFile("README.md", "# fixture\n");
        writeFile("src/main/java/com/framstag/llmaj/Main.java", "class Main {}\n");
        writeFile("src/main/java/com/framstag/llmaj/AnalysisContext.java", "class AnalysisContext {}\n");
        writeFile("src/main/java/com/framstag/llmaj/nested/Nested.java", "class Nested {}\n");
        writeFile("src/main/resources/logback.xml", "<configuration/>\n");
        writeFile("src/test/java/com/framstag/llmaj/SiblingTest.java", "class SiblingTest {}\n");
        writeFile("src/test/java/com/framstag/llmaj/example/SampleTest.java", "class SampleTest {}\n");

        context = new AnalysisContext(projectRoot, projectRoot, Collections.emptyMap(), null);

        filesystemTool = new FilesystemTool(context);
        fileIOTool = new FileIOTool(context);
    }

    private void writeFile(String relativePath, String content) throws IOException {
        Path file = projectRoot.resolve(relativePath);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }

    @Test
    void GetAllFilesInDirWithoutSubdir() throws IOException {
        List<String> result = filesystemTool.getAllFilesInDir("src/main/java/com/framstag/llmaj");

        assertEquals(List.of(
                "src/main/java/com/framstag/llmaj/AnalysisContext.java",
                "src/main/java/com/framstag/llmaj/Main.java"), result.stream().sorted().toList(),
                "the scan must report the files of the directory and not descend into its subdirectory");
    }

    @Test
    void GetAllFilesInDirWithSubdir() throws IOException {
        List<FilesInDirectory> result = filesystemTool.getAllFilesInDirRecursively("src/test/java/com/framstag/llmaj");

        assertEquals(List.of(
                new FilesInDirectory("src/test/java/com/framstag/llmaj", List.of("SiblingTest.java")),
                new FilesInDirectory("src/test/java/com/framstag/llmaj/example", List.of("SampleTest.java"))),
                result.stream()
                        .sorted(Comparator.comparing(FilesInDirectory::directory))
                        .map(entry -> new FilesInDirectory(entry.directory(),
                                entry.files().stream().sorted().toList()))
                        .toList());
    }

    @Test
    void fileExistsInRoot() {
        String result = filesystemTool.fileExists("pom.xml");

        assertEquals("true", result);
    }

    @Test
    void fileExistsInSub() {
        String result = filesystemTool.fileExists("src/main/resources/logback.xml");

        assertEquals("true", result);
    }

    @Test
    void fileExistsRelativeOutside() {
        String result = filesystemTool.fileExists("../bla.txt");

        assertEquals("ERROR", result);
    }

    @Test
    void findMatchingFileInRootDir() throws IOException {
        List<FilesInDirectory> result = filesystemTool.getMatchingFilesInDirRecursively("",List.of("pom.xml"),Optional.of(true));

        assertEquals(1, result.size());
        assertEquals("", result.getFirst().directory());
        assertEquals("pom.xml", result.getFirst().files().getFirst());
    }

    @Test
    void findMatchingFileInSubDir() throws IOException {
        List<FilesInDirectory> result = filesystemTool.getMatchingFilesInDirRecursively("",List.of("Main.java"),Optional.of(true));

        assertEquals(1, result.size());
        assertEquals("src/main/java/com/framstag/llmaj", result.getFirst().directory());
        assertEquals("Main.java", result.getFirst().files().getFirst());
    }

    @Test
    void findExactlyMatchingFileInSubDir() throws IOException {
        List<FilesInDirectory> result = filesystemTool.getMatchingFilesInDirRecursively("src",List.of("logback.xml"),Optional.of(true));

        assertEquals(1, result.size());
        assertEquals("src/main/resources", result.getFirst().directory());
        assertEquals("logback.xml", result.getFirst().files().getFirst());
    }

    @Test
    void readExistingFile() throws IOException {
        String fileContent = fileIOTool.readFile("pom.xml");

        assertEquals("<project/>\n", fileContent);
    }

    @Test
    void readNonExistingFile() {
        String fileContent = fileIOTool.readFile("pommes.xml");

        assertTrue(fileContent.contains("pommes.xml"),
                "the tool result must name the file it could not read, got: " + fileContent);
        assertTrue(fileContent.contains("cannot be read"),
                "the tool result must name the condition, got: " + fileContent);
    }

    @Test
    void readFileOutsideRoot() throws IOException {
        String fileContent = fileIOTool.readFile("../pom.xml");

        assertTrue(fileContent.contains("../pom.xml"),
                "the tool result must name the path it refused, got: " + fileContent);
        assertTrue(fileContent.contains("not inside the project root"),
                "the tool result must name the condition, got: " + fileContent);
    }

    @Test
    void countFilesOutsideRoot() throws IOException {
        int matchingFilesCount = filesystemTool.getFilesCount("..","*.java");

        assertEquals(0,matchingFilesCount);
    }

    @Test
    void countFilesSubdir() throws IOException {
        int matchingFilesCount = filesystemTool.getFilesCount("src/main/resources","*.xml");

        assertEquals(1,matchingFilesCount);
    }

    @Test
    void countFilesSubdirNoMatch() throws IOException {
        int matchingFilesCount = filesystemTool.getFilesCount("src/main/resources","*.fun");

        assertEquals(0,matchingFilesCount);
    }

    @Test
    void getFileCountForFileTypeOneTypeWildcard() throws IOException {
        List<CountPerWildcard> result = filesystemTool.fileCountPerFileType("src/main/resources", List.of("*.xml"));

        assertEquals(List.of(new CountPerWildcard("*.xml",1)),result);
    }

    @Test
    void getFileCountForFileTypeOneTypeFile() throws IOException {
        List<CountPerWildcard> result = filesystemTool.fileCountPerFileType(".", List.of("pom.xml"));

        assertEquals(List.of(new CountPerWildcard("pom.xml",1)),result);
    }

    @Test
    void theFileCountPerFileTypeVisitorContinuesWhenAFileCannotBeVisited() {
        Map<String,Integer> counts = new HashMap<>();
        FileCountPerFileTypeVisitor visitor =
                new FileCountPerFileTypeVisitor(List.of("*.java"), counts);

        FileVisitResult result = visitor.visitFileFailed(Paths.get("vanished.java"), new NoSuchFileException("vanished.java"));

        assertEquals(FileVisitResult.CONTINUE, result);
        assertTrue(counts.isEmpty(), "a file that cannot be visited must not be counted");
    }

    @Test
    void getFileCountPerFileTypeCountsAFileAndASubdirectory(@TempDir Path projectRoot) throws IOException {
        Files.createFile(projectRoot.resolve("top.txt"));
        Files.createDirectories(projectRoot.resolve("sub"));
        Files.createFile(projectRoot.resolve("sub").resolve("nested.txt"));

        AnalysisContext tempContext = new AnalysisContext(projectRoot, projectRoot, Collections.emptyMap(), null);
        FilesystemTool tool = new FilesystemTool(tempContext);

        List<CountPerWildcard> result = tool.fileCountPerFileType("", List.of("*.txt"));

        assertEquals(List.of(new CountPerWildcard("*.txt", 2)), result);
    }

    @Test
    void getFileCountPerFileTypeSurvivesFilesThatChangeDuringTheScan(@TempDir Path projectRoot) throws Exception {
        Path scanDir = Files.createDirectories(projectRoot.resolve("scan"));
        Files.createFile(scanDir.resolve("stable.txt"));

        AnalysisContext tempContext = new AnalysisContext(projectRoot, projectRoot, Collections.emptyMap(), null);
        FilesystemTool tool = new FilesystemTool(tempContext);

        AtomicBoolean mutating = new AtomicBoolean(true);
        Thread mutator = new Thread(() -> {
            int counter = 0;
            while (mutating.get()) {
                Path transientFile = scanDir.resolve("transient" + (counter++ % 8) + ".txt");
                try {
                    Files.writeString(transientFile, "content");
                    Files.deleteIfExists(transientFile);
                } catch (IOException e) {
                    // the file vanished again, which is exactly the situation under test
                }
            }
        });
        mutator.start();

        try {
            for (int scan = 0; scan < 50; scan++) {
                assertDoesNotThrow(() -> tool.fileCountPerFileType("scan", List.of("*.txt")),
                        "the scan must survive files that vanish while it runs");
            }
        } finally {
            mutating.set(false);
            mutator.join();
        }
    }

    @Test
    void getFileCountPerFileTypeAndDirectoryWildcard() throws IOException {
        List<CountPerWildcardAndDirectory> result = filesystemTool.fileCountPerFileTypeAndDirectory("src/main/resources", List.of("*.xml"));

        assertEquals(List.of(new CountPerWildcardAndDirectory("src/main/resources","*.xml",1)),result);

    }

    @Test
    void getFileCountPerFileTypeAndDirectoryFile() throws IOException {
        List<CountPerWildcardAndDirectory> result = filesystemTool.fileCountPerFileTypeAndDirectory(".", List.of("pom.xml"));

        assertEquals(List.of(new CountPerWildcardAndDirectory("","pom.xml",1)),result);

    }

    @Test
    void theFileCountVisitorContinuesWhenAFileCannotBeVisited() {
        Map<DirectoryAndWildcard,Integer> counts = new HashMap<>();
        FileCountPerFileTypeAndDirectoryVisitor visitor =
                new FileCountPerFileTypeAndDirectoryVisitor(projectRoot, List.of("*.java"), counts);

        FileVisitResult result = visitor.visitFileFailed(Paths.get("vanished.java"), new NoSuchFileException("vanished.java"));

        assertEquals(FileVisitResult.CONTINUE, result);
        assertTrue(counts.isEmpty(), "a file that cannot be visited must not be counted");
    }

    @Test
    void getFileCountPerFileTypeAndDirectoryCountsAFileAndASubdirectory(@TempDir Path projectRoot) throws IOException {
        Files.createFile(projectRoot.resolve("top.txt"));
        Files.createDirectories(projectRoot.resolve("sub"));
        Files.createFile(projectRoot.resolve("sub").resolve("nested.txt"));

        AnalysisContext tempContext = new AnalysisContext(projectRoot, projectRoot, Collections.emptyMap(), null);
        FilesystemTool tool = new FilesystemTool(tempContext);

        List<CountPerWildcardAndDirectory> result = tool.fileCountPerFileTypeAndDirectory("", List.of("*.txt"));

        assertEquals(2, result.size());
        assertTrue(result.contains(new CountPerWildcardAndDirectory("", "*.txt", 1)),
                "the file in the root directory must be counted, got: " + result);
        assertTrue(result.contains(new CountPerWildcardAndDirectory("sub", "*.txt", 1)),
                "the file in the subdirectory must be counted, got: " + result);
    }

    @Test
    void getFileCountPerFileTypeAndDirectorySurvivesFilesThatChangeDuringTheScan(@TempDir Path projectRoot) throws Exception {
        Path scanDir = Files.createDirectories(projectRoot.resolve("scan"));
        Files.createFile(scanDir.resolve("stable.txt"));

        AnalysisContext tempContext = new AnalysisContext(projectRoot, projectRoot, Collections.emptyMap(), null);
        FilesystemTool tool = new FilesystemTool(tempContext);

        AtomicBoolean mutating = new AtomicBoolean(true);
        Thread mutator = new Thread(() -> {
            int counter = 0;
            while (mutating.get()) {
                Path transientFile = scanDir.resolve("transient" + (counter++ % 8) + ".txt");
                try {
                    Files.writeString(transientFile, "content");
                    Files.deleteIfExists(transientFile);
                } catch (IOException e) {
                    // the file vanished again, which is exactly the situation under test
                }
            }
        });
        mutator.start();

        try {
            for (int scan = 0; scan < 50; scan++) {
                assertDoesNotThrow(() -> tool.fileCountPerFileTypeAndDirectory("scan", List.of("*.txt")),
                        "the scan must survive files that vanish while it runs");
            }
        } finally {
            mutating.set(false);
            mutator.join();
        }
    }
}
