package com.studiomediatech.example.ai.semantic;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

@Component
public class SemanticQueryCompiler {

    private static final Pattern NULL_FILTER = Pattern.compile(
            "^([A-Za-z][A-Za-z0-9_]*)\\s+is\\s+(not\\s+)?null$", Pattern.CASE_INSENSITIVE);
    private static final Pattern VALUE_FILTER = Pattern.compile(
            "^([A-Za-z][A-Za-z0-9_]*)\\s*(>=|<=|!=|=|>|<|contains)\\s*(.+)$", Pattern.CASE_INSENSITIVE);

    private final SemanticCatalogService catalogs;

    public SemanticQueryCompiler(SemanticCatalogService catalogs) {
        this.catalogs = catalogs;
    }

    public String compile(SemanticModel.SemanticQuery query) {
        SemanticModel.Dataset dataset = catalogs.dataset("services");
        Map<String, SemanticModel.Field> fields = fields(dataset);
        Map<String, SemanticModel.Metric> metrics = metrics(dataset);

        List<String> dimensions = unique(safe(query.dimensions()));
        List<String> metricNames = unique(safe(query.metrics()));
        if (metricNames.isEmpty()) {
            throw new IllegalArgumentException("At least one metric is required");
        }

        List<String> select = new ArrayList<>();
        for (String name : dimensions) {
            SemanticModel.Field field = fields.get(name.toLowerCase(Locale.ROOT));
            if (field == null) {
                throw new IllegalArgumentException("Unknown dimension: " + name);
            }
            select.add(quote(field.expression()) + " AS " + quote(name));
        }
        for (String name : metricNames) {
            SemanticModel.Metric metric = metrics.get(name.toLowerCase(Locale.ROOT));
            if (metric == null) {
                throw new IllegalArgumentException("Unknown metric: " + name);
            }
            select.add(metricExpression(metric, fields) + " AS " + quote(name));
        }

        StringBuilder sql = new StringBuilder("SELECT ")
                .append(String.join(", ", select))
                .append(" FROM ")
                .append(quoteSource(dataset.source()));

        List<String> filters = new ArrayList<>();
        for (String filter : safe(query.filters())) {
            filters.add(compileFilter(filter, fields));
        }
        if (!filters.isEmpty()) {
            sql.append(" WHERE ").append(String.join(" AND ", filters));
        }
        if (!dimensions.isEmpty()) {
            sql.append(" GROUP BY ");
            for (int i = 1; i <= dimensions.size(); i++) {
                sql.append(i == 1 ? "" : ", ").append(i);
            }
        }
        sql.append(" LIMIT ").append(Math.clamp(query.maxRows(), 1, 200));
        return sql.toString();
    }

    private String metricExpression(SemanticModel.Metric metric, Map<String, SemanticModel.Field> fields) {
        String fieldName = metric.field();
        SemanticModel.Field field = fieldName == null ? null : fields.get(fieldName.toLowerCase(Locale.ROOT));
        if (!"count_rows".equals(metric.aggregation()) && field == null) {
            throw new IllegalArgumentException("Metric " + metric.name() + " has an unknown field");
        }
        String column = field == null ? null : quote(field.expression());

        return switch (metric.aggregation()) {
            case "count_rows" -> "count(*)";
            case "count_distinct" -> "count(DISTINCT " + column + ")";
            case "count_if" -> "count(*) FILTER (WHERE " + column + ")";
            case "avg", "min", "max", "sum" -> metric.aggregation() + "(" + column + ")";
            default -> throw new IllegalArgumentException("Unsupported aggregation: " + metric.aggregation());
        };
    }

    private String compileFilter(String filter, Map<String, SemanticModel.Field> fields) {
        if (filter == null || filter.isBlank()) {
            throw new IllegalArgumentException("Filter must not be blank");
        }
        String value = filter.strip();

        Matcher nullMatcher = NULL_FILTER.matcher(value);
        if (nullMatcher.matches()) {
            SemanticModel.Field field = requireField(fields, nullMatcher.group(1));
            return quote(field.expression()) + (nullMatcher.group(2) == null ? " IS NULL" : " IS NOT NULL");
        }

        Matcher matcher = VALUE_FILTER.matcher(value);
        if (!matcher.matches()) {
            throw new IllegalArgumentException("Invalid filter: " + filter);
        }
        SemanticModel.Field field = requireField(fields, matcher.group(1));
        String operator = matcher.group(2).toLowerCase(Locale.ROOT);
        String rawValue = matcher.group(3).strip();
        String column = quote(field.expression());

        if ("contains".equals(operator)) {
            requireStringField(field, filter);
            return "contains(" + column + ", " + stringLiteral(rawValue) + ")";
        }
        return column + " " + operator.toUpperCase(Locale.ROOT) + " " + literal(rawValue, field.datatype());
    }

    private static SemanticModel.Field requireField(Map<String, SemanticModel.Field> fields, String name) {
        SemanticModel.Field field = fields.get(name.toLowerCase(Locale.ROOT));
        if (field == null) {
            throw new IllegalArgumentException("Unknown filter field: " + name);
        }
        return field;
    }

    private static void requireStringField(SemanticModel.Field field, String filter) {
        String datatype = field.datatype() == null ? "" : field.datatype().toLowerCase(Locale.ROOT);
        if (!datatype.contains("string") && !datatype.contains("varchar") && !datatype.contains("text")) {
            throw new IllegalArgumentException("contains is only supported for text fields: " + filter);
        }
    }

    private static String literal(String rawValue, String datatype) {
        String value = unquote(rawValue);
        String type = datatype == null ? "" : datatype.toLowerCase(Locale.ROOT);

        if (type.contains("int") || type.contains("decimal") || type.contains("double") || type.contains("float")) {
            try {
                return new BigDecimal(value).toPlainString();
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Expected a number, got: " + rawValue);
            }
        }
        if (type.contains("bool")) {
            if ("true".equalsIgnoreCase(value)) {
                return "true";
            }
            if ("false".equalsIgnoreCase(value)) {
                return "false";
            }
            throw new IllegalArgumentException("Expected true or false, got: " + rawValue);
        }
        return stringLiteral(value);
    }

    private static String unquote(String value) {
        if (value.length() >= 2
                && ((value.startsWith("'") && value.endsWith("'")) || (value.startsWith("\"") && value.endsWith("\"")))) {
            return value.substring(1, value.length() - 1);
        }
        return value;
    }

    private static String stringLiteral(String value) {
        return "'" + value.replace("'", "''") + "'";
    }

    private static String quote(String identifier) {
        return "\"" + identifier.replace("\"", "\"\"") + "\"";
    }

    private static String quoteSource(String source) {
        return String.join(".", Arrays.stream(source.split("\\."))
                .map(SemanticQueryCompiler::quote)
                .toList());
    }

    private static Map<String, SemanticModel.Field> fields(SemanticModel.Dataset dataset) {
        Map<String, SemanticModel.Field> fields = new LinkedHashMap<>();
        for (SemanticModel.Field field : dataset.fields()) {
            fields.put(field.name().toLowerCase(Locale.ROOT), field);
        }
        return fields;
    }

    private static Map<String, SemanticModel.Metric> metrics(SemanticModel.Dataset dataset) {
        Map<String, SemanticModel.Metric> metrics = new LinkedHashMap<>();
        for (SemanticModel.Metric metric : dataset.metrics()) {
            metrics.put(metric.name().toLowerCase(Locale.ROOT), metric);
        }
        return metrics;
    }

    private static List<String> unique(List<String> values) {
        return values.stream().map(String::strip).distinct().toList();
    }

    private static List<String> safe(List<String> values) {
        if (values == null) {
            return List.of();
        }
        return values.stream().filter(value -> value != null && !value.isBlank()).toList();
    }
}
