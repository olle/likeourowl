package com.studiomediatech.example.ai.cli;

import java.io.PrintWriter;

import org.springframework.context.annotation.Profile;
import org.springframework.shell.core.command.CommandContext;
import org.springframework.shell.core.command.annotation.Command;
import org.springframework.stereotype.Component;

import com.studiomediatech.example.ai.status.LlmStatus;
import com.studiomediatech.example.ai.status.LlmStatusService;

@Component
@Profile("cli")
class StatusCommands {

    private final LlmStatusService statusService;

    StatusCommands(LlmStatusService statusService) {
        this.statusService = statusService;
    }

    @Command(name = "status", group = "LikeOurOwl", description = "Check the LLM connection")
    void status(CommandContext context) {
        LlmStatus status = statusService.check();
        PrintWriter out = context.outputWriter();

        if (status.connected()) {
            out.println("LLM connection OK: " + status.model() + " at " + status.baseUrl());
        } else {
            out.println("LLM connection FAILED: " + status.detail());
            out.println("  Server: " + status.baseUrl());
            out.println("  Model:  " + status.model());
        }
        out.flush();
    }
}
