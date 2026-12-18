package com.studiomediatech.example.ai.chat;

import com.studiomediatech.example.ai.data.ServicesQueryTool;
import com.studiomediatech.example.ai.semantic.SemanticCatalogService;
import com.studiomediatech.example.ai.semantic.SemanticQueryTool;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.DependsOn;

@Configuration
class ChatClientConfig {

    @Bean
    @DependsOn("servicesDataLoader")
    ChatClient chatClient(ChatClient.Builder builder,
            SemanticCatalogService semanticCatalog,
            ServicesQueryTool queryTool,
            SemanticQueryTool semanticTool,
            @Value("${likeourowl.chat.system-prompt}") String systemPrompt) {

        String prompt = systemPrompt + "\n\n" + semanticCatalog.promptView() + """

                Tool guidance:
                - Use list_metrics to discover logical metrics/dimensions and filter syntax.
                - Use describe_metric when a metric name is ambiguous.
                - Use query_metrics for counts, delays, cancellations, rankings, and trends.
                - Use describe_services/sample_services/services_column_stats for physical data inspection.
                - Use query_services only as a last resort for queries the semantic tools cannot express.

                SQL rules for query_services:
                - Quote every identifier with double quotes; physical names contain spaces and colons.
                - Send one read-only statement per call (SELECT/WITH/SHOW/DESCRIBE/SUMMARIZE), no semicolon.
                - Prefer aggregates and LIMIT; avoid dumping raw rows.
                - If a query fails, read the error, adjust, and retry.
                """;

        return builder.defaultSystem(prompt).defaultTools(queryTool, semanticTool).build();
    }
}
