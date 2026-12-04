package com.studiomediatech.example.ai.status;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.model.openai.autoconfigure.OpenAiChatProperties;
import org.springframework.ai.model.openai.autoconfigure.OpenAiCommonProperties;

class LlmStatusServiceTest {

    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void reportsConnectedWhenModelIsListed() throws Exception {
        startServer(200, """
                {"data":[{"id":"other"},{"id":"test-model"}]}
                """);

        LlmStatus status = service().check();

        assertThat(status.connected()).isTrue();
        assertThat(status.model()).isEqualTo("test-model");
    }

    @Test
    void reportsDisconnectedWhenModelIsMissing() throws Exception {
        startServer(200, """
                {"data":[{"id":"other"}]}
                """);

        LlmStatus status = service().check();

        assertThat(status.connected()).isFalse();
        assertThat(status.detail()).contains("not listed");
    }

    @Test
    void reportsAuthenticationFailures() throws Exception {
        startServer(401, "{}");

        LlmStatus status = service().check();

        assertThat(status.connected()).isFalse();
        assertThat(status.detail()).contains("authentication failed");
    }

    private LlmStatusService service() {
        OpenAiCommonProperties connectionProperties = new OpenAiCommonProperties();
        connectionProperties.setBaseUrl("http://localhost:" + server.getAddress().getPort() + "/v1/");
        connectionProperties.setApiKey("test-key");

        OpenAiChatProperties chatProperties = new OpenAiChatProperties();
        chatProperties.setModel("test-model");

        return new LlmStatusService(connectionProperties, chatProperties);
    }

    private void startServer(int statusCode, String body) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/models", exchange -> {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(statusCode, bytes.length);
            try (var out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
    }
}
