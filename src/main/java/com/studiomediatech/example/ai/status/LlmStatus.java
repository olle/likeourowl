package com.studiomediatech.example.ai.status;

public record LlmStatus(boolean connected, String baseUrl, String model, String detail) {

    public static LlmStatus connected(String baseUrl, String model) {
        return new LlmStatus(true, baseUrl, model, "OK");
    }

    public static LlmStatus disconnected(String baseUrl, String model, String detail) {
        return new LlmStatus(false, baseUrl, model, detail);
    }
}
