package com.studiomediatech.example.ai.data;

import java.util.List;
import java.util.Map;
import java.util.function.Function;

import com.studiomediatech.example.ai.tracking.Hashes;
import com.studiomediatech.example.ai.tracking.InteractionLogService;
import com.studiomediatech.example.ai.tracking.QueryContext;

import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Component
public class ServicesQueryTool {

    private static final int DEFAULT_MAX_ROWS = 50;
    private static final int MAX_ROWS = 200;

    private final ServicesContextRepository repository;
    private final InteractionLogService interactionLog;

    ServicesQueryTool(ServicesContextRepository repository, InteractionLogService interactionLog) {
        this.repository = repository;
        this.interactionLog = interactionLog;
    }

    @Tool(name = "query_services", description = """
            Runs one read-only DuckDB query against the Dutch railway 'services'
            table (March 2025, ~1.9M rows) and returns rows as a markdown table.
            Use semantic tools first. This is a last-resort escape hatch for
            counts, filters, grouping, joins/CTEs, and rankings not covered by
            the semantic metrics. Allowed statements: SELECT, WITH, SHOW,
            DESCRIBE, SUMMARIZE. Quote identifiers with double quotes, send a
            single statement, and omit trailing semicolons. Returns at most 200 rows.
            """)
    public String queryServices(
            @ToolParam(description = "A single read-only SQL statement (SELECT/WITH/SHOW/DESCRIBE/SUMMARIZE)") String sql,
            @ToolParam(description = "Max rows to return (1-200). Default 50.", required = false) Integer maxRows,
            ToolContext toolContext) {
        int limit = normalizeLimit(maxRows);
        return runTool("query_services", sql + "|" + limit, toolContext, toolCallId -> {
            List<Map<String, Object>> rows = repository.find(sql, limit, queryContext(toolContext, toolCallId));
            return new Outcome(MarkdownTables.toMarkdown(rows, limit), rows.size());
        });
    }

    @Tool(name = "describe_services", description = """
            Returns the 'services' table schema and column names. Use this before
            querying when you are unsure about physical column names or types.
            """)
    public String describeServices(ToolContext toolContext) {
        return runTool("describe_services", "", toolContext, toolCallId -> new Outcome(
                "Columns: " + String.join(", ", repository.columns()) + "\n\n```sql\n" + repository.schema() + "\n```",
                0));
    }

    @Tool(name = "sample_services", description = """
            Returns a small sample of rows from the 'services' table to understand
            value formats (dates, times, station names, delay fields).
            """)
    public String sampleServices(
            @ToolParam(description = "Number of sample rows (1-20). Default 5.", required = false) Integer rows,
            ToolContext toolContext) {
        int limit = rows == null ? 5 : Math.clamp(rows, 1, 20);
        return runTool("sample_services", String.valueOf(limit), toolContext, toolCallId -> {
            List<Map<String, Object>> sample = repository.sample(limit, queryContext(toolContext, toolCallId));
            return new Outcome(MarkdownTables.toMarkdown(sample, limit), sample.size());
        });
    }

    @Tool(name = "services_column_stats", description = """
            Returns basic stats for one exact physical column: row count,
            non-null count, distinct count, min and max.
            """)
    public String servicesColumnStats(
            @ToolParam(description = "Exact column name from the services table") String column,
            ToolContext toolContext) {
        if (!StringUtils.hasText(column)) {
            return "Query failed: column name is required. Use describe_services to see available columns.";
        }
        return runTool("services_column_stats", column, toolContext, toolCallId -> {
            List<Map<String, Object>> stats = repository.columnStats(column,
                    queryContext(toolContext, toolCallId));
            return new Outcome(MarkdownTables.toMarkdown(stats, 1), stats.size());
        });
    }

    private String runTool(String toolName, String arguments, ToolContext toolContext,
            Function<String, Outcome> work) {
        String interactionId = interactionId(toolContext);
        String toolCallId = interactionLog.startTool(interactionId, toolName, Hashes.sha256(arguments));
        long started = System.nanoTime();
        try {
            Outcome outcome = work.apply(toolCallId);
            interactionLog.completeTool(toolCallId, Hashes.sha256(outcome.result()), outcome.rowCount(), true, null,
                    elapsedMillis(started));
            return outcome.result();
        } catch (Exception e) {
            String errorType = e.getClass().getSimpleName();
            interactionLog.completeTool(toolCallId, null, 0, false, errorType, elapsedMillis(started));
            return "Query failed: " + message(e);
        }
    }

    private QueryContext queryContext(ToolContext toolContext, String toolCallId) {
        String interactionId = interactionId(toolContext);
        if (!StringUtils.hasText(interactionId)) {
            return null;
        }
        return new QueryContext(interactionId, toolCallId, "query_services");
    }

    private static String interactionId(ToolContext toolContext) {
        if (toolContext == null) {
            return null;
        }
        Object value = toolContext.getContext().get("interactionId");
        return value == null ? null : String.valueOf(value);
    }

    private static int normalizeLimit(Integer maxRows) {
        if (maxRows == null) {
            return DEFAULT_MAX_ROWS;
        }
        return Math.clamp(maxRows, 1, MAX_ROWS);
    }

    private static long elapsedMillis(long started) {
        return (System.nanoTime() - started) / 1_000_000;
    }

    private static String message(Exception exception) {
        return StringUtils.hasText(exception.getMessage()) ? exception.getMessage()
                : exception.getClass().getSimpleName();
    }

    private record Outcome(String result, long rowCount) {
    }
}
