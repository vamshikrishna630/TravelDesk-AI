# TravelDesk AI v2.0

Smart Enterprise Travel Assistant — governed full-stack enterprise AI capstone built across milestones M1–M5.

## Repository Layout
- `db/migrations/`: MariaDB 11.8+ native vector store (`VECTOR(384)`, MHNSW cosine index), KB governance tables, transactional `booking_transaction`, append-only `booking_status_history` (with DB triggers blocking `UPDATE`/`DELETE`), and `escalation_case`.
- `backend-mcp-server/`: Java 21, Spring Boot 3.5.x, Spring AI 1.1.x MCP Server using **Streamable HTTP only** (`spring.ai.mcp.server.protocol=STREAMABLE`, endpoint `/mcp`), exposing:
  1. `BookingTransactionTool` (idempotent booking creation + initial status history)
  2. `BookingStatusTool` (ownership-checked status lookup + permitted next action)
  3. `EscalationTool` (human-support escalation creation + residual PII scrubbing + linked history)
- `backend-api/`: *(M2–M3)* Spring AI advisor chain, modular RAG (`>= 0.50`), PII redaction, HITL approvals, `FileSystemTools` audit logger, agentic pattern, REST + SSE APIs.
- `frontend-angular/`: *(M4)* Role-aware Angular SPA.
- `prompts/`: *(M3)* Versioned Spring AI `PromptTemplate` / `.st` files.
- `docs/`: *(M5)* Architecture diagrams, env guide, KB sample set, OpenAPI spec, demo script, threat model.

## M1 Quickstart
```bash
cp .env.example .env
docker compose up -d mariadb
mvn -f backend-mcp-server/pom.xml verify
```
