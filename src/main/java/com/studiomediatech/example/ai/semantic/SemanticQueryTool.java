package com.studiomediatech.example.ai.semantic;

import java.util.List;
import java.util.Map;
import java.util.function.Function;

import com.studiomediatech.example.ai.data.MarkdownTables;
import com.studiomediatech.example.ai.data.ServicesContextRepository;
import com.studiomediatech.example.ai.tracking.Hashes;
import com.studiomediatech.example.ai.tracking.InteractionLogService;
import com.studiomediatech.example.ai.tracking.QueryContext;

import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Component
public class SemanticQueryTool {

    private static final int DEFAULT_MAX_ROWS = 50;
    private static final int MAX_ROWS = 200;
    private static final String DATASET = "services";

    private final SemanticCatalogService catalogs;
    private final SemanticQueryCompiler compiler;
    private final ServicesContextRepository repository;
    private final InteractionLogService interactionLog;

    SemanticQueryTool(SemanticCatalogService catalogs, SemanticQueryCompiler compiler,
            ServicesContextRepository repository, InteractionLogService interactionLog) {
        this.catalogs = catalogs;
        this.compiler = compiler;
        this.repository = repository;
        this.interactionLog = interactionLog;
    }

    @Tool(name = "list_metrics", description = """
            Lists the semantic model: available dimensions, metrics, aliases,
            guidance, and filter syntax for Dutch railway data. Call this first
            when unsure which logical metric or dimension to use.
            """)
    public String listMetrics(ToolContext toolContext) {
        return runTool("list_metrics", "", toolContext,
                toolCallId -> new Outcome(catalogs.promptView(), 0));
    }

    @Tool(name = "describe_metric", description = """
            Explains one semantic metric: what it measures, which field it uses,
            and common aliases. Use this before query_metrics when a metric name
            is ambiguous.
            """)
    public String describeMetric(
            @ToolParam(description = "Metric name from list_metrics") String metric,
            ToolContext toolContext) {
        return runTool("describe_metric", String.valueOf(metric), toolContext, toolCallId -> {
            SemanticModel.Metric definition = catalogs.metric(DATASET, metric);
            String result = definition.name()
                    + " (" + definition.aggregation()
                    + (definition.field() == null ? "" : " over " + definition.field()) + "): "
                    + definition.description();
            if (definition.aiContext() != null && definition.aiContext().synonyms() != null) {
                result += "\nAliases: " + String.join(", ", definition.aiContext().synonyms());
            }
            return new Outcome(result, 0);
        });
    }

    @Tool(name = "query_metrics", description = """
            Runs a governed semantic query against Dutch railway data and returns
            a markdown table. Use logical metric/dimension names from list_metrics.
            Supports counts, distinct counts, averages, min/max, sums, filters,
            and group-by breakdowns. Prefer this over query_services.
            """)
    public String queryMetrics(
            @ToolParam(description = "Metric names, e.g. stopCount, averageDepartureDelay") List<String> metrics,
            @ToolParam(description = "Dimension names to group by, e.g. stationName, serviceDate", required = false) List<String> groupBy,
            @ToolParam(description = "Filters like 'serviceDate=2025-03-14' or 'stationName contains Utrecht'", required = false) List<String> filters,
            @ToolParam(description = "Max rows to return (1-200). Default 50.", required = false) Integer maxRows,
            ToolContext toolContext) {
        int limit = maxRows == null ? DEFAULT_MAX_ROWS : Math.clamp(maxRows, 1, MAX_ROWS);
        String arguments = "metrics=" + safe(metrics) + "|groupBy=" + safe(groupBy) + "|filters=" + safe(filters)
                + "|maxRows=" + limit;
        return runTool("query_metrics", arguments, toolContext, toolCallId -> {
            SemanticModel.SemanticQuery query = new SemanticModel.SemanticQuery(metrics, groupBy, filters, limit);
            String sql = compiler.compile(query);
            List<Map<String, Object>> rows = repository.find(sql, limit,
                    queryContext(toolContext, toolCallId));
            String result = "Semantic query: " + arguments
                    + "\nSQL:\n```sql\n" + sql + "\n```\n\n" + MarkdownTables.toMarkdown(rows, limit);
            return new Outcome(result, rows.size());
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
        return new QueryContext(interactionId, toolCallId, "query_metrics");
    }

    private static String interactionId(ToolContext toolContext) {
        if (toolContext == null) {
            return null;
        }
        Object value = toolContext.getContext().get("interactionId");
        return value == null ? null : String.valueOf(value);
    }

    private static List<String> safe(List<String> values) {
        return values == null ? List.of() : values;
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
