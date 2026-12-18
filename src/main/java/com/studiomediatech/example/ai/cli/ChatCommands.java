package com.studiomediatech.example.ai.cli;

import java.io.PrintWriter;
import java.net.ConnectException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import org.jline.reader.EndOfFileException;
import org.jline.reader.UserInterruptException;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.model.openai.autoconfigure.OpenAiCommonProperties;
import org.springframework.context.annotation.Profile;
import org.springframework.shell.core.InputReader;
import org.springframework.shell.core.command.CommandContext;
import org.springframework.shell.core.command.annotation.Arguments;
import org.springframework.shell.core.command.annotation.Command;
import org.springframework.stereotype.Component;

import com.studiomediatech.example.ai.tracking.Hashes;
import com.studiomediatech.example.ai.tracking.InteractionLogService;

@Component
@Profile("cli")
class ChatCommands {

    private static final int MAX_HISTORY_MESSAGES = 20;

    private final ChatClient chatClient;
    private final InteractionLogService interactions;
    private final String baseUrl;
    private final List<Message> history = new ArrayList<>();
    private String conversationId = UUID.randomUUID().toString();

    ChatCommands(ChatClient chatClient, OpenAiCommonProperties connectionProperties,
            InteractionLogService interactions) {
        this.chatClient = chatClient;
        this.baseUrl = connectionProperties.getBaseUrl();
        this.interactions = interactions;
    }

    @Command(name = "ask", group = "LikeOurOwl", description = "Ask a single question about the railway data",
            help = "The question can be typed without quotes: ask how many stops did Utrecht Centraal have?")
    void ask(@Arguments List<String> words, CommandContext context) {
        String question = String.join(" ", words).strip();
        if (question.isEmpty()) {
            context.outputWriter().println("Usage: ask <question>");
            return;
        }
        reply(question, context.outputWriter());
    }

    @Command(name = "chat", group = "LikeOurOwl", description = "Start an interactive conversation",
            help = "Type /exit to return to the shell and /clear to forget the conversation.")
    void chat(CommandContext context) throws Exception {
        PrintWriter out = context.outputWriter();
        InputReader in = context.inputReader();

        out.println("Chat mode - '/exit' returns to the shell, '/clear' forgets the conversation.");
        while (true) {
            String line;
            try {
                line = in.readInput("you> ");
            } catch (EndOfFileException e) {
                return;
            } catch (UserInterruptException e) {
                out.println();
                return;
            }
            if (line == null) {
                return;
            }
            String input = line.strip();
            if (input.isEmpty()) {
                continue;
            }
            if (input.equalsIgnoreCase("/exit") || input.equalsIgnoreCase("/quit")) {
                return;
            }
            if (input.equalsIgnoreCase("/clear")) {
                forget(out);
                continue;
            }
            reply(input, out);
        }
    }

    @Command(name = "forget", group = "LikeOurOwl", description = "Forget the conversation so far")
    void forget(CommandContext context) {
        forget(context.outputWriter());
    }

    private void forget(PrintWriter out) {
        history.clear();
        conversationId = UUID.randomUUID().toString();
        out.println("Conversation cleared.");
        out.flush();
    }

    private void reply(String question, PrintWriter out) {
        StringBuilder answer = new StringBuilder();
        AtomicBoolean printing = new AtomicBoolean(false);
        long started = System.nanoTime();
        String interactionId = interactions.start("cli", conversationId, Hashes.sha256(question));

        out.print("owl> ");
        out.flush();
        try {
            chatClient.prompt()
                    .messages(history)
                    .user(question)
                    .toolContext(Map.of("interactionId", interactionId))
                    .stream()
                    .content()
                    .doOnNext(chunk -> {
                        String text = printing.get() ? chunk : chunk.stripLeading();
                        if (text.isEmpty()) {
                            return;
                        }
                        printing.set(true);
                        out.print(text);
                        out.flush();
                        answer.append(text);
                    })
                    .blockLast();
            interactions.complete(interactionId, true, null, elapsedMillis(started));
        } catch (Exception e) {
            interactions.complete(interactionId, false, e.getClass().getSimpleName(), elapsedMillis(started));
            out.println();
            out.println("! Model call failed: " + rootCauseMessage(e));
            if (looksLikeConnectionProblem(e)) {
                out.println("  Is the model server at " + baseUrl + " running?");
            }
            out.flush();
            return;
        }
        out.println();
        out.flush();

        remember(question, answer.toString());
    }

    private void remember(String question, String answer) {
        history.add(new UserMessage(question));
        history.add(new AssistantMessage(answer));
        while (history.size() > MAX_HISTORY_MESSAGES) {
            history.removeFirst();
        }
    }

    private static long elapsedMillis(long started) {
        return (System.nanoTime() - started) / 1_000_000;
    }

    private static String rootCauseMessage(Throwable throwable) {
        Throwable cause = throwable;
        while (cause.getCause() != null && cause.getCause() != cause) {
            cause = cause.getCause();
        }
        return cause.getMessage() != null ? cause.getMessage() : cause.getClass().getSimpleName();
    }

    private static boolean looksLikeConnectionProblem(Throwable throwable) {
        for (Throwable cause = throwable; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConnectException || cause instanceof SocketException
                    || cause instanceof SocketTimeoutException || cause instanceof UnknownHostException) {
                return true;
            }
            String message = cause.getMessage();
            if (message != null) {
                String lower = message.toLowerCase(Locale.ROOT);
                if (lower.contains("connect") || lower.contains("socket")
                        || lower.contains("timeout") || lower.contains("unreachable")) {
                    return true;
                }
            }
            if (cause.getCause() == cause) {
                break;
            }
        }
        return false;
    }
}
