package com.framstag.llmaj.lc4j;

import dev.langchain4j.agent.tool.ToolSpecification;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The contract of the task tool filter: the whitelist keeps, the blacklist carves out of the
 * whitelist, a pattern matches the whole tool name, and no tool is kept twice.
 */
public class ToolFilterTest {

    private static final List<ToolSpecification> SPECIFICATIONS = List.of(
            specification("filesystem_get_all_files_in_dir"),
            specification("filesystem_delete_file"),
            specification("fileio_read_file"),
            specification("sbom_read_dependencies"));

    private static ToolSpecification specification(String name) {
        return ToolSpecification.builder().name(name).build();
    }

    private static List<String> names(ToolFilter filter) {
        return filter.filter(SPECIFICATIONS).stream()
                .map(ToolSpecification::name)
                .toList();
    }

    @Test
    void emptyWhitelistAndEmptyBlacklistPermitEveryTool() {
        assertEquals(
                List.of("filesystem_get_all_files_in_dir", "filesystem_delete_file",
                        "fileio_read_file", "sbom_read_dependencies"),
                names(new ToolFilter(List.of(), List.of())));
    }

    @Test
    void whitelistKeepsExactlyTheNamedTool() {
        assertEquals(
                List.of("filesystem_get_all_files_in_dir"),
                names(new ToolFilter(List.of("filesystem_get_all_files_in_dir"), List.of())));
    }

    @Test
    void whitelistPatternKeepsTheMatchingTools() {
        assertEquals(
                List.of("filesystem_get_all_files_in_dir", "filesystem_delete_file"),
                names(new ToolFilter(List.of("filesystem_.*"), List.of())));
    }

    @Test
    void aWhitelistPatternMatchesTheWholeNameOnly() {
        assertTrue(names(new ToolFilter(List.of("filesystem"), List.of())).isEmpty(),
                "a prefix pattern without a wildcard must not match");
        assertFalse(names(new ToolFilter(List.of("filesystem"), List.of()))
                        .contains("filesystem_get_all_files_in_dir"),
                "an unanchored pattern must not permit a tool whose name merely starts with it");
    }

    @Test
    void whitelistThatMatchesNothingPermitsNothing() {
        assertTrue(names(new ToolFilter(List.of("no_such_tool_.*"), List.of())).isEmpty());
    }

    @Test
    void blacklistAloneDeniesAll() {
        assertTrue(names(new ToolFilter(List.of(), List.of(".*"))).isEmpty());
    }

    @Test
    void blacklistRemovesAToolTheWhitelistPermits() {
        assertEquals(
                List.of("filesystem_get_all_files_in_dir"),
                names(new ToolFilter(List.of("filesystem_.*"), List.of("filesystem_delete_.*"))));
    }

    @Test
    void blacklistDoesNotGrantAToolTheWhitelistRejects() {
        assertEquals(
                List.of("sbom_read_dependencies"),
                names(new ToolFilter(List.of("sbom_.*"), List.of("filesystem_.*"))),
                "a tool the whitelist rejects must stay rejected even when no blacklist pattern matches it");
    }

    @Test
    void aToolOnBothListsIsDenied() {
        assertEquals(
                List.of("filesystem_delete_file"),
                names(new ToolFilter(List.of("filesystem_.*"),
                        List.of("filesystem_get_all_files_in_dir"))));
    }

    @Test
    void aToolMatchedBySeveralPatternsIsKeptOnce() {
        assertEquals(
                List.of("filesystem_get_all_files_in_dir"),
                names(new ToolFilter(List.of("filesystem_get_.*", "filesystem_get_all.*"),
                        List.of("nothing_matches_.*"))));
    }

    @Test
    void aToolMatchingWhitelistAndNotBlacklistIsKeptOnce() {
        assertEquals(
                List.of("filesystem_get_all_files_in_dir"),
                names(new ToolFilter(List.of("filesystem_get_.*"), List.of("fileio_.*"))));
    }

    @Test
    void anInvalidPatternIsReportedWhileTheTaskLoads() {
        assertFalse(ToolFilter.isValidPattern("filesystem_("),
                "an unusable regular expression must be recognised before a run starts");
        assertTrue(ToolFilter.isValidPattern("filesystem_.*"));
        assertFalse(ToolFilter.isValidPattern(null));
    }

    @Test
    void constructingWithAnInvalidPatternFails() {
        assertThrows(RuntimeException.class,
                () -> new ToolFilter(List.of("filesystem_("), List.of()),
                "a filter with an unusable pattern must not be built silently");
    }
}
