package com.framstag.llmaj.lc4j;

import dev.langchain4j.agent.tool.ToolSpecification;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Selects the tools a task may use: the whitelist keeps, the blacklist carves out of the whitelist,
 * and a pattern matches the whole tool name. An empty whitelist permits every tool.
 * <p>
 * The patterns are compiled once, when the filter is built, so an unusable pattern is reported by
 * {@link #isValidPattern(String)} while the task definitions are loaded instead of on the first
 * model request.
 */
public class ToolFilter {
    private final List<Pattern> whitelist;
    private final List<Pattern> blacklist;

    public ToolFilter(List<String> whitelist,
                      List<String> blacklist) {
        this.whitelist = compile(whitelist);
        this.blacklist = compile(blacklist);
    }

    /**
     * Whether the given whitelist or blacklist pattern is a regular expression the filter can use.
     * <p>
     * The task definition loader asks this before a run starts, so a task with an unusable pattern
     * is rejected as a task definition error.
     */
    public static boolean isValidPattern(String pattern) {
        try {
            Pattern.compile(pattern);
            return true;
        } catch (PatternSyntaxException | NullPointerException e) {
            return false;
        }
    }

    private static List<Pattern> compile(List<String> patterns) {
        List<Pattern> compiled = new ArrayList<>(patterns.size());

        for (String pattern : patterns) {
            compiled.add(Pattern.compile(pattern));
        }

        return compiled;
    }

    List<ToolSpecification> filter(List<ToolSpecification> specifications)
    {
        if (whitelist.isEmpty() && blacklist.isEmpty()) {
            return specifications;
        }

        List<ToolSpecification> result = new ArrayList<>(specifications.size());

        for (ToolSpecification specification : specifications) {
            if (isPermitted(specification.name())) {
                result.add(specification);
            }
        }

        return result;
    }

    /**
     * One rule decides, so a specification is kept at most once and a blacklist entry can never
     * grant a tool the whitelist does not permit.
     */
    boolean isPermitted(String toolName) {
        if (!whitelist.isEmpty() && !matchesAny(whitelist, toolName)) {
            return false;
        }

        return !matchesAny(blacklist, toolName);
    }

    private static boolean matchesAny(List<Pattern> patterns, String toolName) {
        for (Pattern pattern : patterns) {
            if (pattern.matcher(toolName).matches()) {
                return true;
            }
        }

        return false;
    }
}
