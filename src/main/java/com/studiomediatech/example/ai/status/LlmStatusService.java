package com.studiomediatech.example.ai.status;

import java.time.Duration;

import org.springframework.ai.model.openai.autoconfigure.OpenAiChatProperties;
import org.springframework.ai.model.openai.autoconfigure.OpenAiCommonProperties;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import tools.jackson.databind.JsonNode;

/**
 * Checks that the configured model server is reachable and actually offers the
 * configured chat model. Uses the lightweight {@code /models} endpoint, so a
 * check does not generate tokens or run a tool call.
 */
@Service
public class LlmStatusService {

    private final RestClient restClient;
    private final String baseUrl;
    private final String model;

    LlmStatusService(OpenAiCommonProperties connectionProperties, OpenAiChatProperties chatProperties) {
        this.baseUrl = stripTrailingSlash(connectionProperties.getBaseUrl());
        this.model = chatProperties.getModel();
        this.restClient = RestClient.builder()
                .requestFactory(requestFactory())
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + connectionProperties.getApiKey())
                .build();
    }

    public LlmStatus check() {
        try {
            JsonNode body = restClient.get()
                    .uri(baseUrl + "/models")
                    .retrieve()
                    .body(JsonNode.class);

            if (body == null || !body.path("data").isArray()) {
                return LlmStatus.disconnected(baseUrl, model, "unexpected response from /models");
            }

            for (JsonNode entry : body.path("data")) {
                JsonNode id = entry.get("id");
                if (id != null && model.equals(id.asString())) {
                    return LlmStatus.connected(baseUrl, model);
                }
            }
            return LlmStatus.disconnected(baseUrl, model,
                    "model '" + model + "' is not listed by the server");
        } catch (RestClientResponseException e) {
            return LlmStatus.disconnected(baseUrl, model, httpProblem(e));
        } catch (ResourceAccessException e) {
            return LlmStatus.disconnected(baseUrl, model, rootCause(e));
        } catch (RestClientException e) {
            return LlmStatus.disconnected(baseUrl, model, rootCause(e));
        }
    }

    private static SimpleClientHttpRequestFactory requestFactory() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(3));
        factory.setReadTimeout(Duration.ofSeconds(5));
        return factory;
    }

    private static String httpProblem(RestClientResponseException e) {
        return switch (e.getStatusCode().value()) {
            case 401, 403 -> "authentication failed (check the API key)";
            case 404 -> "/models endpoint not found";
            default -> "HTTP " + e.getStatusCode().value() + " " + e.getStatusText();
        };
    }

    private static String rootCause(Throwable throwable) {
        Throwable cause = throwable;
        while (cause.getCause() != null && cause.getCause() != cause) {
            cause = cause.getCause();
        }
        String message = cause.getMessage();
        if (message == null || message.isBlank()) {
            return cause.getClass().getSimpleName();
        }
        return cause.getClass().getSimpleName() + ": " + message;
    }

    private static String stripTrailingSlash(String url) {
        int end = url.length();
        while (end > 0 && url.charAt(end - 1) == '/') {
            end--;
        }
        return url.substring(0, end);
    }
}
