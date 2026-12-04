JAVA_HOME := $(or $(shell unset JAVA_HOME; /usr/libexec/java_home -v 25 2>/dev/null),$(JAVA_HOME))
export JAVA_HOME

.PHONY: verify v
verify v:
	./mvnw verify

# Interactive Spring Shell chat in the terminal (the 'cli' profile).
.PHONY: start
start:
	./mvnw -q spring-boot:run -Dspring-boot.run.arguments=--cli

# Local Ollama model server (docker-compose.yml).
.PHONY: ai-up ai-down ai-model
ai-up:
	docker compose up -d

ai-down:
	docker compose down

# Pull a model into the running Ollama container:
#   make ai-model MODEL=qwen3:8b
ai-model:
	docker compose exec ollama ollama pull $(or $(MODEL),$(or $(LIKEOUROWL_OLLAMA_MODEL),qwen3:8b))
