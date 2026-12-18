package com.studiomediatech.example.ai.semantic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.ObjectMapper;

class SemanticQueryCompilerTest {

    private final SemanticCatalogService catalogs = catalogs();
    private final SemanticQueryCompiler compiler = new SemanticQueryCompiler(catalogs);

    @Test
    void compilesMetricsDimensionsAndFilters() {
        String sql = compiler.compile(new SemanticModel.SemanticQuery(
                List.of("stopCount", "averageArrivalDelay"),
                List.of("stationName", "serviceDate"),
                List.of("stationName contains Utrecht", "serviceDate>=2025-03-14"),
                10));

        assertThat(sql).isEqualTo(
                "SELECT \"Stop:Station name\" AS \"stationName\", \"Service:Date\" AS \"serviceDate\", "
                        + "count(*) AS \"stopCount\", avg(\"Stop:Arrival delay\") AS \"averageArrivalDelay\" "
                        + "FROM \"main\".\"services\" WHERE contains(\"Stop:Station name\", 'Utrecht') "
                        + "AND \"Service:Date\" >= '2025-03-14' GROUP BY 1, 2 LIMIT 10");
    }

    @Test
    void escapesStringLiterals() {
        String sql = compiler.compile(new SemanticModel.SemanticQuery(
                List.of("serviceCount"),
                List.of("company"),
                List.of("company contains O'Reilly"),
                50));

        assertThat(sql).contains("contains(\"Service:Company\", 'O''Reilly')");
    }

    @Test
    void rejectsUnknownMetricAndDimension() {
        assertThatThrownBy(() -> compiler.compile(new SemanticModel.SemanticQuery(
                List.of("unknownMetric"), List.of(), List.of(), 10)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Unknown metric: unknownMetric");

        assertThatThrownBy(() -> compiler.compile(new SemanticModel.SemanticQuery(
                List.of("stopCount"), List.of("unknownField"), List.of(), 10)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Unknown dimension: unknownField");
    }

    @Test
    void loadsVersionedCatalog() {
        assertThat(catalogs.version()).startsWith("1.0-");
        assertThat(catalogs.promptView()).contains("query_metrics", "serviceDate", "averageDepartureDelay");
    }

    private static SemanticCatalogService catalogs() {
        try {
            return new SemanticCatalogService(new ObjectMapper());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
