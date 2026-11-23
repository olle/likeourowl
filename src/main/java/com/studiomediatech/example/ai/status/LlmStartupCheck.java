package com.studiomediatech.example.ai.status;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Fails startup when the model server cannot be reached, so the application
 * never comes up in a state where every chat call would fail.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class LlmStartupCheck implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(LlmStartupCheck.class);

    private final LlmStatusService statusService;

    LlmStartupCheck(LlmStatusService statusService) {
        this.statusService = statusService;
    }

    @Override
    public void run(ApplicationArguments args) {
        LlmStatus status = statusService.check();
        if (!status.connected()) {
            throw new IllegalStateException("LLM connection check failed: " + status.detail()
                    + " (server: " + status.baseUrl() + ", model: " + status.model() + ")");
        }
        log.info("LLM connection OK: {} at {}", status.model(), status.baseUrl());
    }
}
