package com.studiomediatech.example.ai.data;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.studiomediatech.example.ai.tracking.InteractionLogService;
import com.studiomediatech.example.ai.tracking.QueryContext;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Read-only access to the railway services context data in DuckDB.
 * <p>
 * Intended as the context source for the AI models: {@link #schema()} gives a
 * compact description of the table for prompting, and {@link #find(String)}
 * runs ad-hoc SELECT queries with a hard row cap.
 */
@Repository
public class ServicesContextRepository {

    private static final int DEFAULT_MAX_ROWS = 100;
    private static final int HARD_MAX_ROWS = 1_000;

    private final JdbcTemplate jdbc;
    private final InteractionLogService interactionLog;

    public ServicesContextRepository(JdbcTemplate jdbc, InteractionLogService interactionLog) {
        this.jdbc = jdbc;
        this.interactionLog = interactionLog;
    }

    public long rowCount() {
        Long count = jdbc.queryForObject("SELECT count(*) FROM services", Long.class);
        return count != null ? count : 0;
    }

    /**
     * The table definition as a single CREATE TABLE statement, suitable for
     * inclusion in a prompt.
     */
    public String schema() {
        List<Map<String, Object>> columns = jdbc.queryForList("DESCRIBE services");

        StringBuilder ddl = new StringBuilder("CREATE TABLE services (\n");
        for (int i = 0; i < columns.size(); i++) {
            Map<String, Object> column = columns.get(i);
            ddl.append("  \"").append(column.get("column_name")).append("\" ").append(column.get("column_type"));
            ddl.append(i < columns.size() - 1 ? ",\n" : "\n");
        }
        return ddl.append(");").toString();
    }

    public List<Map<String, Object>> find(String sql) {
        return find(sql, DEFAULT_MAX_ROWS, null);
    }

    public List<String> columns() {
        return jdbc.queryForList("DESCRIBE services").stream()
                .map(row -> String.valueOf(row.get("column_name")))
                .toList();
    }

    public List<Map<String, Object>> sample(int maxRows) {
        return sample(maxRows, null);
    }

    public List<Map<String, Object>> sample(int maxRows, QueryContext context) {
        int limit = Math.clamp(maxRows, 1, 20);
        return find("SELECT * FROM services", limit, context);
    }

    public List<Map<String, Object>> columnStats(String column) {
        return columnStats(column, null);
    }

    public List<Map<String, Object>> columnStats(String column, QueryContext context) {
        String quoted = quotedColumn(column);
        String sql = "SELECT "
                + "count(*) AS row_count, "
                + "count(" + quoted + ") AS non_null_count, "
                + "count(DISTINCT " + quoted + ") AS distinct_count, "
                + "min(" + quoted + ") AS min_value, "
                + "max(" + quoted + ") AS max_value "
                + "FROM services";
        return find(sql, 1, context);
    }

    private String quotedColumn(String column) {
        if (column == null || column.isBlank()) {
            throw new IllegalArgumentException("Column name is required");
        }
        String name = column.strip();
        boolean exists = columns().stream().anyMatch(name::equals);
        if (!exists) {
            throw new IllegalArgumentException("Unknown column: " + name + ". Available columns: " + String.join(", ", columns()));
        }
        return "\"" + name.replace("\"", "\"\"") + "\"";
    }

    private static String normalize(String sql) {
        String statement = sql == null ? "" : sql.strip();
        while (statement.endsWith(";")) {
            statement = statement.substring(0, statement.length() - 1).stripTrailing();
        }
        return statement;
    }

    private static boolean isMetadataStatement(String lower) {
        return lower.startsWith("show") || lower.startsWith("describe") || lower.startsWith("summarize");
    }

    /**
     * Runs a single read-only query and returns at most {@code maxRows} rows.
     *
     * @throws IllegalArgumentException if the statement is not read-only SQL
     */
    public List<Map<String, Object>> find(String sql, int maxRows) {
        return find(sql, maxRows, null);
    }

    public List<Map<String, Object>> find(String sql, int maxRows, QueryContext context) {
        long started = System.nanoTime();
        try {
            String statement = normalize(sql);
            String lower = statement.toLowerCase(Locale.ROOT);
            if (!lower.startsWith("select") && !lower.startsWith("with")
                    && !lower.startsWith("show") && !lower.startsWith("describe")
                    && !lower.startsWith("summarize")) {
                throw new IllegalArgumentException(
                        "Only read-only queries are allowed (SELECT/WITH/SHOW/DESCRIBE/SUMMARIZE)");
            }
            if (statement.contains(";")) {
                throw new IllegalArgumentException("Only a single statement is allowed (no semicolon)");
            }

            int limit = Math.clamp(maxRows, 1, HARD_MAX_ROWS);
            String executable = isMetadataStatement(lower) ? statement
                    : "SELECT * FROM (" + statement + ") AS result LIMIT " + limit;

            List<Map<String, Object>> rows = jdbc.query(executable, (rs, rowNum) -> {
                var row = new LinkedHashMap<String, Object>();
                var meta = rs.getMetaData();
                for (int i = 1; i <= meta.getColumnCount(); i++) {
                    row.put(meta.getColumnLabel(i), rs.getObject(i));
                }
                return row;
            });
            List<Map<String, Object>> result = isMetadataStatement(lower) && rows.size() > limit
                    ? rows.subList(0, limit) : rows;
            interactionLog.logQuery(context, statement, result.size(), elapsedMillis(started), true, null);
            return result;
        } catch (RuntimeException e) {
            interactionLog.logQuery(context, sql, 0, elapsedMillis(started), false, e.getClass().getSimpleName());
            throw e;
        }
    }

    private static long elapsedMillis(long started) {
        return (System.nanoTime() - started) / 1_000_000;
    }
}
