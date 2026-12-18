package com.studiomediatech.example.ai.chat;

import java.util.Map;

import com.studiomediatech.example.ai.tracking.Hashes;
import com.studiomediatech.example.ai.tracking.InteractionLogService;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import reactor.core.publisher.Flux;

@RestController
@RequestMapping("/api/chat")
class ChatController {

    private final ChatClient chatClient;
    private final InteractionLogService interactions;

    ChatController(ChatClient chatClient, InteractionLogService interactions) {
        this.chatClient = chatClient;
        this.interactions = interactions;
    }

    @PostMapping
    ChatReply chat(@RequestBody ChatRequest request) {
        requireMessage(request);
        long started = System.nanoTime();
        String interactionId = interactions.start("http", request.conversationId(), Hashes.sha256(request.message()));
        try {
            String reply = chatClient.prompt()
                    .user(request.message())
                    .toolContext(Map.of("interactionId", interactionId))
                    .call()
                    .content();
            interactions.complete(interactionId, true, null, elapsedMillis(started));
            return new ChatReply(reply);
        } catch (RuntimeException e) {
            interactions.complete(interactionId, false, e.getClass().getSimpleName(), elapsedMillis(started));
            throw e;
        }
    }

    @PostMapping(path = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    Flux<String> stream(@RequestBody ChatRequest request) {
        requireMessage(request);
        long started = System.nanoTime();
        String interactionId = interactions.start("http", request.conversationId(), Hashes.sha256(request.message()));
        return chatClient.prompt()
                .user(request.message())
                .toolContext(Map.of("interactionId", interactionId))
                .stream()
                .content()
                .doOnComplete(() -> interactions.complete(interactionId, true, null, elapsedMillis(started)))
                .doOnError(e -> interactions.complete(interactionId, false, e.getClass().getSimpleName(),
                        elapsedMillis(started)));
    }

    private static void requireMessage(ChatRequest request) {
        if (request == null || !StringUtils.hasText(request.message())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "message must not be blank");
        }
    }

    private static long elapsedMillis(long started) {
        return (System.nanoTime() - started) / 1_000_000;
    }
}
