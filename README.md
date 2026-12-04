# Do you like our owl?

This is an experiment in using [Spring AI](https://spring.io/projects/spring-ai) to let a language model
talk to real data. A local model, served over an OpenAI-compatible API, gets a single tool
that runs read-only SQL against March 2025 Dutch railway data loaded into DuckDB — 1.9 million rows of
stops, services and delays. Nothing is pre-computed and nothing is hard-coded into the prompt: the model
sees the table schema, writes its own queries, and answers in plain language. You can talk to it from an
interactive terminal (Spring Shell) or over a small HTTP API, whichever you prefer.

## Quickstart

**Prerequisites**

- Java 25
- [Docker](https://www.docker.com/) (for the default [Ollama](https://ollama.com/) model server)

**Start everything with one command:**

```bash
make run
```

This starts Ollama in Docker, pulls or refreshes the `qwen3:8b` model, then compiles and launches
the interactive terminal chat against it. The model lives in a Docker volume, so later starts are
fast.

On first start the railway data is downloaded into `data/likeourowl.duckdb` (about 2 seconds, 36 MB);
later starts reuse it. Then just type a question at the prompt:

```
likeourowl> how many stops in total?
owl> There were 1,902,543 stops in March 2025.

likeourowl> which station had the highest average maximum delay?
owl> ...
```

Anything that is not a command is sent to the model. `ask <question>` does the same as one explicit
turn, `chat` starts a conversation with follow-up context, `forget` clears it, `status` checks the
LLM connection, and `help` lists everything. `quit` exits.

The same connection check runs on startup; if the model server is unreachable or the configured
model is not listed, the application fails with an error instead of starting with a broken chat.

Use a different model with `make run MODEL=qwen3:4b` (any name `ollama pull` accepts). Stop the
model server with `make ai-down` (or `docker compose down -v` to also remove downloaded models).

## Other ways to run

**LM Studio instead of Ollama**

Point the app at your [LM Studio](https://lmstudio.ai/) server, with a chat model loaded and its
local server running:

```bash
export SPRING_AI_OPENAI_BASE_URL=http://localhost:1234/v1
make start
```

The URL must include `/v1`. The model name is set in
`src/main/resources/application.properties` (`spring.ai.openai.chat.options.model`, default
`qwen/qwen3.8-27b`) — change it to whatever `GET /v1/models` reports.

**Just the web API**

The same app can serve HTTP instead of the terminal. Start the default Ollama setup, then run the
app without the `--cli` flag:

```bash
make ai-up
make ai-model
SPRING_AI_OPENAI_BASE_URL=http://localhost:11434/v1 \
SPRING_AI_OPENAI_CHAT_OPTIONS_MODEL=qwen3:8b \
SPRING_AI_OPENAI_CHAT_OPTIONS_REASONING_EFFORT=none \
./mvnw spring-boot:run
```

```bash
curl -s -X POST http://localhost:8080/api/chat \
  -H 'Content-Type: application/json' \
  -d '{"message":"how many stops did Utrecht Centraal have?"}'
```

`POST /api/chat` returns `{"reply":"..."}`; `POST /api/chat/stream` streams the answer as
server-sent events.

**Ollama, step by step**

`make run` does this for you; the individual steps are:

```bash
make ai-up      # start Ollama on http://localhost:11434
make ai-model   # pull or refresh qwen3:8b (override: MODEL=qwen3:4b)
make start      # run the terminal chat
```

`make ai-up` passes the selected model to Docker Compose, which pulls it on first start. The
`make start` target connects to whatever is configured in `application.properties`, so when running
the steps separately, point it at Ollama and disable Qwen3's thinking mode first:

```bash
export SPRING_AI_OPENAI_BASE_URL=http://localhost:11434/v1
export SPRING_AI_OPENAI_CHAT_OPTIONS_MODEL=qwen3:8b
export SPRING_AI_OPENAI_CHAT_OPTIONS_REASONING_EFFORT=none
make start
```

`reasoning_effort=none` turns off Qwen3's thinking mode, which otherwise
produces long reasoning loops on the OpenAI-compatible endpoint.
