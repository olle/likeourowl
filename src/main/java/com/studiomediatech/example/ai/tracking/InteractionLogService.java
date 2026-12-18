package com.studiomediatech.example.ai.tracking;

import java.util.UUID;

import com.studiomediatech.example.ai.semantic.SemanticCatalogService;

import org.springframework.ai.model.openai.autoconfigure.OpenAiChatProperties;
import org.springframework.ai.model.openai.autoconfigure.OpenAiCommonProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.DependsOn;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import jakarta.annotation.PostConstruct;

@Service
@DependsOn("servicesDataLoader")
public class InteractionLogService {

    private final JdbcTemplate jdbc;
    private final String model;
    private final String baseUrlHash;
    private final String semanticVersion;
    private final String promptHash;

    public InteractionLogService(JdbcTemplate jdbc,
            OpenAiCommonProperties connectionProperties,
            OpenAiChatProperties chatProperties,
            SemanticCatalogService semanticCatalog,
            @Value("${likeourowl.chat.system-prompt}") String systemPrompt) {
        this.jdbc = jdbc;
        this.model = chatProperties.getModel();
        this.baseUrlHash = Hashes.sha256(String.valueOf(connectionProperties.getBaseUrl()));
        this.semanticVersion = semanticCatalog.version();
        this.promptHash = Hashes.sha256(systemPrompt + "\n" + semanticCatalog.promptView());
    }

    @PostConstruct
    void createTables() {
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS chat_interaction (
                    id VARCHAR NOT NULL,
                    source VARCHAR NOT NULL,
                    conversation_id VARCHAR,
                    created_at_ms BIGINT NOT NULL,
                    model VARCHAR,
                    base_url_hash VARCHAR,
                    semantic_version VARCHAR,
                    prompt_hash VARCHAR,
                    user_hash VARCHAR,
                    status VARCHAR NOT NULL,
                    error_type VARCHAR,
                    latency_ms BIGINT NOT NULL
                )
                """);
        Long errorTypeColumns = jdbc.queryForObject("""
                SELECT count(*)
                FROM information_schema.columns
                WHERE table_name = 'chat_interaction' AND column_name = 'error_type'
                """, Long.class);
        if (errorTypeColumns == null || errorTypeColumns == 0) {
            jdbc.execute("ALTER TABLE chat_interaction ADD COLUMN error_type VARCHAR");
        }
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS tool_call_log (
                    id VARCHAR NOT NULL,
                    interaction_id VARCHAR,
                    tool_name VARCHAR NOT NULL,
                    arguments_hash VARCHAR,
                    result_hash VARCHAR,
                    row_count BIGINT,
                    success BOOLEAN NOT NULL,
                    error_type VARCHAR,
                    duration_ms BIGINT NOT NULL,
                    created_at_ms BIGINT NOT NULL
                )
                """);
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS query_log (
                    id VARCHAR NOT NULL,
                    interaction_id VARCHAR,
                    tool_call_id VARCHAR,
                    sql_hash VARCHAR,
                    row_count BIGINT,
                    success BOOLEAN NOT NULL,
                    error_type VARCHAR,
                    duration_ms BIGINT NOT NULL,
                    created_at_ms BIGINT NOT NULL
                )
                """);
    }

    public String start(String source, String conversationId, String userHash) {
        String id = UUID.randomUUID().toString();
        jdbc.update("""
                INSERT INTO chat_interaction
                    (id, source, conversation_id, created_at_ms, model, base_url_hash,
                     semantic_version, prompt_hash, user_hash, status, latency_ms)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'running', 0)
                """, id, source, conversationId, System.currentTimeMillis(), model, baseUrlHash,
                semanticVersion, promptHash, userHash);
        return id;
    }

    public void complete(String interactionId, boolean success, String errorType, long latencyMs) {
        if (!StringUtils.hasText(interactionId)) {
            return;
        }
        jdbc.update("""
                UPDATE chat_interaction
                SET status = ?, latency_ms = ?, error_type = ?
                WHERE id = ?
                """, success ? "completed" : "failed", latencyMs, errorType, interactionId);
    }

    public String startTool(String interactionId, String toolName, String argumentsHash) {
        if (!StringUtils.hasText(interactionId)) {
            return null;
        }
        String id = UUID.randomUUID().toString();
        jdbc.update("""
                INSERT INTO tool_call_log
                    (id, interaction_id, tool_name, arguments_hash, result_hash, row_count,
                     success, error_type, duration_ms, created_at_ms)
                VALUES (?, ?, ?, ?, NULL, NULL, FALSE, NULL, 0, ?)
                """, id, interactionId, toolName, argumentsHash, System.currentTimeMillis());
        return id;
    }

    public void completeTool(String toolCallId, String resultHash, long rowCount, boolean success,
            String errorType, long durationMs) {
        if (!StringUtils.hasText(toolCallId)) {
            return;
        }
        jdbc.update("""
                UPDATE tool_call_log
                SET result_hash = ?, row_count = ?, success = ?, error_type = ?, duration_ms = ?
                WHERE id = ?
                """, resultHash, rowCount, success, errorType, durationMs, toolCallId);
    }

    public void logQuery(QueryContext context, String sql, long rowCount, long durationMs,
            boolean success, String errorType) {
        if (context == null || !StringUtils.hasText(context.interactionId())) {
            return;
        }
        jdbc.update("""
                INSERT INTO query_log
                    (id, interaction_id, tool_call_id, sql_hash, row_count, success,
                     error_type, duration_ms, created_at_ms)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID().toString(), context.interactionId(), context.toolCallId(),
                Hashes.sha256(String.valueOf(sql)), rowCount, success, errorType, durationMs,
                System.currentTimeMillis());
    }
}
