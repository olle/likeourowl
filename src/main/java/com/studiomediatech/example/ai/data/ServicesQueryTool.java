package com.studiomediatech.example.ai.data;

import java.util.List;
import java.util.Map;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Exposes the railway context data to the model as a tool.
 */
@Component
public class ServicesQueryTool {

    private static final int DEFAULT_MAX_ROWS = 50;
    private static final int MAX_ROWS = 200;

    private final ServicesContextRepository repository;

    ServicesQueryTool(ServicesContextRepository repository) {
        this.repository = repository;
    }

    @Tool(name = "query_services", description = """
            Runs one read-only DuckDB query against the Dutch railway 'services'
            table (March 2025, ~1.9M rows) and returns rows as a markdown table.
            Use this for counts, filters, grouping, joins/CTEs, and rankings.
            Allowed statements: SELECT, WITH, SHOW, DESCRIBE, SUMMARIZE.
            Rules: quote identifiers with double quotes (column names contain
            spaces/colons), send a single statement, no trailing semicolon.
            Prefer aggregates and LIMIT for large results. Returns at most 200 rows.
            """)
    public String queryServices(
            @ToolParam(description = "A single read-only SQL statement (SELECT/WITH/SHOW/DESCRIBE/SUMMARIZE)") String sql,
            @ToolParam(description = "Max rows to return (1-200). Default 50.", required = false) Integer maxRows) {
        try {
            List<Map<String, Object>> rows = repository.find(sql, normalizeLimit(maxRows));
            return toMarkdown(rows, normalizeLimit(maxRows));
        } catch (Exception e) {
            // Returned instead of thrown so the model can correct its query
            return "Query failed: " + e.getMessage() + "\nTip: use describe_services or sample_services to inspect columns/data.";
        }
    }

    @Tool(name = "describe_services", description = """
            Returns the 'services' table schema and column names. Use this before
            querying when you are unsure about column names or types.
            """)
    public String describeServices() {
        return "Columns: " + String.join(", ", repository.columns()) + "\n\n```sql\n" + repository.schema() + "\n```";
    }

    @Tool(name = "sample_services", description = """
            Returns a small sample of rows from the 'services' table to understand
            value formats (dates, times, station names, delay fields).
            """)
    public String sampleServices(
            @ToolParam(description = "Number of sample rows (1-20). Default 5.", required = false) Integer rows) {
        int limit = rows == null ? 5 : Math.clamp(rows, 1, 20);
        return toMarkdown(repository.sample(limit), limit);
    }

    @Tool(name = "services_column_stats", description = """
            Returns basic stats for one exact column: row count, non-null count,
            distinct count, min and max. Useful for understanding ranges/categories.
            """)
    public String servicesColumnStats(
            @ToolParam(description = "Exact column name from the services table") String column) {
        if (!StringUtils.hasText(column)) {
            return "Query failed: column name is required. Use describe_services to see available columns.";
        }
        try {
            return toMarkdown(repository.columnStats(column), 1);
        } catch (Exception e) {
            return "Query failed: " + e.getMessage();
        }
    }

    private static int normalizeLimit(Integer maxRows) {
        if (maxRows == null) {
            return DEFAULT_MAX_ROWS;
        }
        return Math.clamp(maxRows, 1, MAX_ROWS);
    }

    private static String toMarkdown(List<Map<String, Object>> rows, int limit) {
        if (rows.isEmpty()) {
            return "No rows returned.";
        }

        var columns = rows.getFirst().keySet();
        var table = new StringBuilder("| ").append(String.join(" | ", columns)).append(" |\n|");
        columns.forEach(column -> table.append("---|"));
        table.append('\n');

        for (Map<String, Object> row : rows) {
            table.append("| ");
            for (String column : columns) {
                Object value = row.get(column);
                table.append(value == null ? "" : formatValue(value)).append(" | ");
            }
            table.append('\n');
        }

        if (rows.size() >= limit) {
            table.append("\n(truncated at ").append(limit).append(" rows)");
        }
        return table.toString();
    }

    private static String formatValue(Object value) {
        String text = String.valueOf(value).replace("|", "\\|");
        if (text.contains("\n")) {
            text = text.replace("\n", "<br/>");
        }
        return text;
    }
}
