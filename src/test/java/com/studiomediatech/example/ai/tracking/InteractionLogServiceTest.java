package com.studiomediatech.example.ai.tracking;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import com.studiomediatech.example.ai.semantic.SemanticCatalogService;

import org.junit.jupiter.api.Test;
import org.springframework.ai.model.openai.autoconfigure.OpenAiChatProperties;
import org.springframework.ai.model.openai.autoconfigure.OpenAiCommonProperties;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import tools.jackson.databind.ObjectMapper;

class InteractionLogServiceTest {

    @Test
    void recordsMetadataAndHashesOnly() throws Exception {
        SingleConnectionDataSource dataSource = new SingleConnectionDataSource("jdbc:duckdb:", true);
        try {
            JdbcTemplate jdbc = new JdbcTemplate(dataSource);
            OpenAiCommonProperties connection = new OpenAiCommonProperties();
            connection.setBaseUrl("http://localhost:1234/v1");
            OpenAiChatProperties chat = new OpenAiChatProperties();
            chat.setModel("test-model");
            SemanticCatalogService semanticCatalog = new SemanticCatalogService(new ObjectMapper());
            InteractionLogService log = new InteractionLogService(jdbc, connection, chat, semanticCatalog, "system");

            log.createTables();
            String interactionId = log.start("http", "conversation-1", Hashes.sha256("secret question"));
            String toolCallId = log.startTool(interactionId, "query_metrics", Hashes.sha256("metrics=stopCount"));
            log.completeTool(toolCallId, Hashes.sha256("answer"), 3, true, null, 5);
            String sql = "SELECT count(*) AS \"stopCount\" FROM \"main\".\"services\" LIMIT 50";
            log.logQuery(new QueryContext(interactionId, toolCallId, "query_metrics"), sql, 3, 7, true, null);
            log.complete(interactionId, true, null, 12);

            Map<String, Object> interaction = jdbc.queryForMap(
                    "SELECT * FROM chat_interaction WHERE id = ?", interactionId);
            assertThat(interaction.get("source")).isEqualTo("http");
            assertThat(interaction.get("conversation_id")).isEqualTo("conversation-1");
            assertThat(interaction.get("model")).isEqualTo("test-model");
            assertThat(interaction.get("status")).isEqualTo("completed");
            assertThat(interaction.get("user_hash")).isEqualTo(Hashes.sha256("secret question"));
            assertThat(interaction.get("user_hash")).isNotEqualTo("secret question");

            Map<String, Object> toolCall = jdbc.queryForMap("SELECT * FROM tool_call_log WHERE id = ?", toolCallId);
            assertThat(toolCall.get("tool_name")).isEqualTo("query_metrics");
            assertThat(toolCall.get("row_count")).isEqualTo(3L);
            assertThat(toolCall.get("success")).isEqualTo(true);

            Map<String, Object> query = jdbc.queryForMap("SELECT * FROM query_log WHERE tool_call_id = ?", toolCallId);
            assertThat(query.get("sql_hash")).isEqualTo(Hashes.sha256(sql));
            assertThat(query.get("sql_hash")).isNotEqualTo(sql);
            assertThat(query.get("row_count")).isEqualTo(3L);
        } finally {
            dataSource.destroy();
        }
    }
}
