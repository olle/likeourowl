# LikeOurOwl — How it works (diagrams)

---

## 1. Overall shape

```mermaid
flowchart LR
    U["User"] -->|"--cli"| APP["LikeOurOwlApplication"]
    U -->|"no --cli"| APP

    APP -->|"profile = cli"| CLI["Spring Shell terminal<br/>web server off"]
    APP -->|"default"| WEB["Spring Web app"]

    CLI --> CC["ChatClient<br/>Spring AI"]
    WEB --> CC

    CC --> LLM["Local LLM<br/>OpenAI-compatible API<br/>Ollama or LM Studio"]
    CC --> TOOL["query_services tool"]
    TOOL --> DB[("DuckDB file<br/>services table<br/>~1.9M rows")]
    DB --> DATA["services-2025-03.csv.gz<br/>loaded once on first start"]
```

---

## 2. Startup & data loading

```mermaid
flowchart TD
    A["App starts"] --> B["LlmStartupCheck<br/>runs first"]
    B --> C["GET /models"]
    C -->|"model found"| D["Startup continues"]
    C -->|"unreachable or missing model"| E["Fail startup<br/>IllegalStateException"]

    D --> F["ServicesDataLoader PostConstruct<br/>runs before ChatClient bean"]
    F --> G{"DuckDB table services exists?"}
    G -->|"yes"| H["Reuse existing table<br/>log row count"]
    G -->|"no"| I["Create DB directory"]
    I --> J["CREATE TABLE services AS<br/>FROM remote csv.gz URL"]
    J --> K["Table ready"]

    H --> L["ChatClientConfig builds ChatClient"]
    K --> L
    L --> M["System prompt = instructions<br/>+ live schema from DESCRIBE services<br/>+ default tool query_services"]
```

---

## 3. Question -> SQL tool -> answer

```mermaid
sequenceDiagram
    autonumber
    participant User as User
    participant UI as CLI or HTTP API
    participant Chat as ChatClient
    participant LLM as Local LLM
    participant Tool as ServicesQueryTool
    participant Repo as ServicesContextRepository
    participant DB as DuckDB

    User->>UI: question about railway data
    UI->>Chat: prompt with user message
    Chat->>LLM: messages + tool schema
    LLM-->>Chat: tool call query_services(sql)
    Chat->>Tool: query_services(sql)
    Tool->>Repo: find(sql, maxRows=50)
    Repo->>Repo: validate SELECT or WITH, single statement, cap rows
    Repo->>DB: SELECT * FROM (user sql) LIMIT n
    DB-->>Repo: rows
    Repo-->>Tool: row maps
    Tool-->>Chat: markdown table or query error text
    Chat->>LLM: tool result
    LLM-->>Chat: plain-language answer
    Chat-->>UI: streamed tokens or reply text
    UI-->>User: answer
```

---

## 4. Two interfaces, same core

```mermaid
flowchart TB
    subgraph CLI["CLI profile (--cli)"]
        IN["Terminal input"] --> P["ChatCommandParser"]
        P -->|"known command"| CMD["status / help / quit"]
        P -->|"anything else"| ASK["ask command"]
        ASK --> REPL["ChatCommands"]
        CHAT["chat REPL<br/>/exit, /clear"] --> REPL
        REPL --> HIST[("in-memory history<br/>max 20 messages")]
        REPL --> STREAM["stream tokens to stdout<br/>owl> ..."]
    end

    subgraph HTTP["Web API (default)"]
        POST1["POST /api/chat<br/>ChatRequest.message"] --> V{"blank message?"}
        V -->|"yes"| E400["400 Bad Request"]
        V -->|"no"| C1["ChatController"]
        POST2["POST /api/chat/stream"] --> V
        C1 --> RESP["ChatReply reply"]
        C1 --> SSE["SSE text stream"]
    end

    REPL --> CC["shared ChatClient"]
    C1 --> CC
    CMD --> STATUS["LlmStatusService.check"]
    STATUS --> MODELS["GET /models"]
```

---

## 5. Safety / config boundaries

```mermaid
flowchart LR
    subgraph Config["Configuration"]
        P1["spring.ai.openai.base-url<br/>must include /v1"]
        P2["spring.ai.openai.chat.options.model"]
        P3["spring.ai.openai.api-key<br/>placeholder for local"]
        P4["data database-path<br/>data services-source"]
    end

    subgraph Guards["Runtime guards"]
        G1["Startup: model must be listed<br/>by GET /models"]
        G2["SQL: only SELECT or WITH<br/>no multi-statements"]
        G3["Rows capped<br/>repo hard max 1000<br/>tool max 50"]
        G4["Tool errors returned as text<br/>model can retry SQL"]
        G5["Identifiers quoted in prompt<br/>columns contain spaces/colons"]
    end

    Config --> APP["Application"]
    APP --> Guards
    Guards --> SAFE["Local, read-only,<br/>schema-driven answers"]
```
