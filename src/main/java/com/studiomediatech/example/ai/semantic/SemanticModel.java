package com.studiomediatech.example.ai.semantic;

import java.util.List;

public final class SemanticModel {

    private SemanticModel() {
    }

    public record Catalog(String version, String name, String description, AiContext aiContext,
            List<Dataset> datasets) {
    }

    public record AiContext(List<String> instructions, List<String> synonyms, List<String> examples) {
    }

    public record Dataset(String name, String source, String description, AiContext aiContext,
            List<Field> fields, List<Metric> metrics) {
    }

    public record Field(String name, String expression, String datatype, String description, AiContext aiContext) {
    }

    public record Metric(String name, String aggregation, String field, String description, AiContext aiContext) {
    }

    public record SemanticQuery(List<String> metrics, List<String> dimensions, List<String> filters, int maxRows) {
    }
}
