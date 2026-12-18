package com.studiomediatech.example.ai.chat;

import com.studiomediatech.example.ai.data.ServicesContextRepository;
import com.studiomediatech.example.ai.data.ServicesQueryTool;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.DependsOn;

@Configuration
class ChatClientConfig {

    @Bean
    @DependsOn("servicesDataLoader") // the prompt embeds the schema, so the data must be loaded first
    ChatClient chatClient(ChatClient.Builder builder,
            ServicesContextRepository repository,
            ServicesQueryTool queryTool,
            @Value("${likeourowl.chat.system-prompt}") String systemPrompt) {

        String prompt = systemPrompt + """


                You can answer questions about Dutch railway services in March 2025
                using the available tools over the DuckDB 'services' table.

                Table schema:
                %s

                Tool guidance:
                - Use `describe_services` if unsure about columns/types.
                - Use `sample_services` to inspect real value formats.
                - Use `services_column_stats` for min/max/distinct counts of one column.
                - Use `query_services` for the actual answer (counts, filters, grouping, rankings, trends).

                SQL rules:
                - Quote every identifier with double quotes; names contain spaces and colons.
                - Send one read-only statement per call (SELECT/WITH/SHOW/DESCRIBE/SUMMARIZE), no semicolon.
                - Prefer aggregates and LIMIT; avoid dumping raw rows.
                - If a query fails, read the error, adjust, and retry.
                """.formatted(repository.schema());

        return builder.defaultSystem(prompt).defaultTools(queryTool).build();
    }
}
