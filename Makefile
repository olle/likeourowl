JAVA_HOME := $(or $(shell unset JAVA_HOME; /usr/libexec/java_home -v 25 2>/dev/null),$(JAVA_HOME))
export JAVA_HOME

.PHONY: verify v
verify v:
	./mvnw verify

# Interactive Spring Shell chat in the terminal (the 'cli' profile).
.PHONY: start
start:
	./mvnw -q spring-boot:run -Dspring-boot.run.arguments=--cli

# Model to serve, overridable on the command line (MODEL=...) or via the
# LIKEOUROWL_OLLAMA_MODEL environment variable.
OLLAMA_MODEL := $(or $(MODEL),$(or $(LIKEOUROWL_OLLAMA_MODEL),qwen3:8b))

# Local Ollama model server (docker-compose.yml).
.PHONY: ai-up ai-down ai-model
ai-up:
	LIKEOUROWL_OLLAMA_MODEL=$(OLLAMA_MODEL) docker compose up -d

ai-down:
	docker compose down

# Pull (or refresh) a model into the running Ollama container:
#   make ai-model MODEL=qwen3:8b
ai-model:
	docker compose exec ollama ollama pull $(OLLAMA_MODEL)

# Everything in one go: start Ollama, ensure the model is up-to-date, then
# compile and run the terminal chat against it.
.PHONY: run
run: ai-up ai-model
	SPRING_AI_OPENAI_BASE_URL=http://localhost:11434/v1 \
	SPRING_AI_OPENAI_CHAT_OPTIONS_MODEL=$(OLLAMA_MODEL) \
	SPRING_AI_OPENAI_CHAT_OPTIONS_REASONING_EFFORT=none \
	./mvnw -q spring-boot:run -Dspring-boot.run.arguments=--cli
