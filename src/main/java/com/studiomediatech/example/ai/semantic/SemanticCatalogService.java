package com.studiomediatech.example.ai.semantic;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.studiomediatech.example.ai.tracking.Hashes;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import tools.jackson.databind.ObjectMapper;

@Component
public class SemanticCatalogService {

    private static final Set<String> AGGREGATIONS = Set.of(
            "count_rows", "count_distinct", "avg", "min", "max", "sum", "count_if");

    private final SemanticModel.Catalog catalog;
    private final String version;
    private final String promptView;

    public SemanticCatalogService(ObjectMapper objectMapper) throws IOException {
        byte[] bytes = new ClassPathResource("semantic/services.json").getContentAsByteArray();
        this.catalog = objectMapper.readValue(new String(bytes, StandardCharsets.UTF_8), SemanticModel.Catalog.class);
        this.version = catalog.version() + "-" + Hashes.shortHash(bytes);
        validate();
        this.promptView = buildPromptView();
    }

    public String version() {
        return version;
    }

    public String promptView() {
        return promptView;
    }

    public SemanticModel.Catalog catalog() {
        return catalog;
    }

    public SemanticModel.Dataset dataset(String name) {
        return catalog.datasets().stream()
                .filter(dataset -> dataset.name().equalsIgnoreCase(name))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown semantic dataset: " + name));
    }

    public SemanticModel.Field field(String datasetName, String name) {
        return dataset(datasetName).fields().stream()
                .filter(field -> field.name().equalsIgnoreCase(name))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown dimension/filter field: " + name));
    }

    public SemanticModel.Metric metric(String datasetName, String name) {
        return dataset(datasetName).metrics().stream()
                .filter(metric -> metric.name().equalsIgnoreCase(name))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown metric: " + name));
    }

    private void validate() {
        if (catalog.name() == null || catalog.name().isBlank()) {
            throw new IllegalStateException("Semantic catalog name is required");
        }
        if (catalog.datasets() == null || catalog.datasets().isEmpty()) {
            throw new IllegalStateException("Semantic catalog must define at least one dataset");
        }

        SemanticModel.Dataset dataset = dataset("services");
        if (dataset.source() == null || dataset.source().isBlank()) {
            throw new IllegalStateException("Dataset source is required");
        }

        Map<String, SemanticModel.Field> fields = new HashMap<>();
        for (SemanticModel.Field field : dataset.fields()) {
            if (field.name() == null || field.expression() == null || field.expression().isBlank()) {
                throw new IllegalStateException("Every field needs a name and expression");
            }
            if (fields.put(field.name().toLowerCase(), field) != null) {
                throw new IllegalStateException("Duplicate semantic field: " + field.name());
            }
        }

        Map<String, SemanticModel.Metric> metrics = new HashMap<>();
        for (SemanticModel.Metric metric : dataset.metrics()) {
            if (metric.name() == null || !AGGREGATIONS.contains(metric.aggregation())) {
                throw new IllegalStateException("Invalid metric: " + metric.name());
            }
            if (!"count_rows".equals(metric.aggregation())
                    && (metric.field() == null || !fields.containsKey(metric.field().toLowerCase()))) {
                throw new IllegalStateException("Metric " + metric.name() + " points to an unknown field");
            }
            if (metrics.put(metric.name().toLowerCase(), metric) != null) {
                throw new IllegalStateException("Duplicate semantic metric: " + metric.name());
            }
        }
    }

    private String buildPromptView() {
        StringBuilder view = new StringBuilder("Semantic model: ")
                .append(catalog.name())
                .append("\nVersion: ")
                .append(version)
                .append('\n');

        appendContext(view, "Model guidance", catalog.aiContext());

        for (SemanticModel.Dataset dataset : catalog.datasets()) {
            view.append("\nDataset: ")
                    .append(dataset.name())
                    .append(" (source ")
                    .append(dataset.source())
                    .append("): ")
                    .append(dataset.description())
                    .append('\n');
            appendContext(view, "Dataset guidance", dataset.aiContext());

            view.append("\nDimensions (use in groupBy and filters):\n");
            for (SemanticModel.Field field : dataset.fields()) {
                view.append("- ")
                        .append(field.name())
                        .append(" [")
                        .append(field.datatype())
                        .append("]: ")
                        .append(field.description());
                appendSynonyms(view, field.aiContext());
                view.append('\n');
            }

            view.append("\nMetrics (use in query_metrics):\n");
            for (SemanticModel.Metric metric : dataset.metrics()) {
                view.append("- ")
                        .append(metric.name())
                        .append(": ")
                        .append(metric.description());
                appendSynonyms(view, metric.aiContext());
                view.append('\n');
            }
        }

        view.append("""

                Filter format: 'field operator value', one filter per item.
                Operators: =, !=, >, >=, <, <=, contains, is null, is not null.
                Example filters: serviceDate=2025-03-14, stationName contains Utrecht, arrivalDelay>=5.
                Always use query_metrics for aggregates; use query_services only as a last resort.
                """);
        return view.toString();
    }

    private static void appendContext(StringBuilder view, String title, SemanticModel.AiContext context) {
        if (context == null) {
            return;
        }
        view.append(title).append(":\n");
        safe(context.instructions()).forEach(value -> view.append("- ").append(value).append('\n'));
        appendSynonyms(view, context);
    }

    private static void appendSynonyms(StringBuilder view, SemanticModel.AiContext context) {
        if (context != null && !safe(context.synonyms()).isEmpty()) {
            view.append(" (aliases: ").append(String.join(", ", safe(context.synonyms()))).append(')');
        }
    }

    private static List<String> safe(List<String> values) {
        return values == null ? List.of() : values;
    }
}
