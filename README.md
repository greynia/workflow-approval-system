# Workflow Approval System

English | [繁體中文](README_zh.md)

A leave-approval platform with a governed AI review layer. Employees file leave requests and
managers approve them; an AI reviewer drafts a risk assessment to assist the approver. The AI
only advises — a deterministic rule engine owns the risk floor — and the same governed backend
tools are exposed to AI agents over the **Model Context Protocol (MCP)**.

**Stack:** Java 17 · Spring Boot 3.5 · PostgreSQL 16 + pgvector · Next.js 16 / React 19 ·
Python (FastMCP, LangGraph) · Gemini · Ollama · Jina Rerank

## Features

- **Leave-approval workflow** — multi-step approval chains, deputy and recall flows,
  leave-quota and holiday-calendar handling, role-based access (employee / manager / admin),
  and an audit log.
- **AI review pipeline** — a deterministic rule engine flags risk and sets a floor; relevant
  company-policy clauses are retrieved with RAG; an LLM drafts a summary, risk level and
  recommendation with policy citations.
- **Deterministic safety guardrail** — the final risk is `max(LLM, rule floor)`, so the model
  can raise risk but never lower it; a flagged request is never recommended for approval, whatever
  the applicant wrote as the reason; the final decision stays with a human approver.
- **Tools exposed to AI agents (MCP)** — the governed backend tools are published as an MCP
  server and connected to Claude Code via a Skill and a least-privilege Subagent. Every agent
  call runs under a dedicated `AI_AGENT` service account and is audited.
- **LangGraph agent** — a Python agent reviews a request with the same MCP tools. Rule evaluation
  and the risk floor are fixed graph nodes around the model, so the result never drops below the
  rules, even if the model underrates the risk, times out or fails.
- **Resilience & observability** — multi-provider fallback (Gemini → Ollama → rule-only);
  provider, token usage, latency, failures and prompt version are recorded per review.

## Architecture

```
Next.js frontend
      │  REST + JWT (httpOnly cookie)
Spring Boot backend   — hexagonal: api / application / domain / infrastructure
  • rule engine + Policy RAG (pgvector) + LLM review + deterministic floor
  • governed, read-only AI endpoints (AI_AGENT / ADMIN only, audited):
        GET /api/ai/requests/{id}/context
        GET /api/ai/requests/{id}/rule-evaluation      ← authoritative risk floor
        GET /api/ai/policy-search
      ▲
      │  HTTP (logs in as ai-agent@system.local)
MCP server (Python / FastMCP)   — 3 tools, thin protocol adapter
      ▲
      │  MCP (stdio)
Claude Code   — leave-review Skill + leave-reviewer Subagent
LangGraph agent   — evaluate_rules → agent → enforce_floor → submit
```

## How AI review works

When a request is created, an asynchronous pipeline runs:

1. **Assemble** the applicant and leave context.
2. **Rule engine** produces hard-rule flags and a risk floor (e.g. frequent leave, new-hire long
   leave, long duration).
3. **Policy RAG** (only when flags fire) — embed the query (`gemini-embedding-001`, 768-dim) →
   pgvector cosine search → optional Jina rerank → top-k policy clauses.
4. **LLM** drafts summary / risk / recommendation / citations, grounded in the retrieved clauses.
5. **Enforce floor** — `final = max(LLM, floor)`; above `LOW`, `APPROVE` becomes `REVIEW_CAREFULLY`.
6. **Persist** the result with full provenance.

If the LLM is unavailable the review degrades to a rule-only result, so the approval flow never
blocks on AI availability.

## Connecting tools to AI agents (MCP)

The three read-only endpoints are wrapped by an MCP server (`agent/`) so any MCP-capable agent
can call them as tools:

| File | Purpose |
|---|---|
| `agent/src/agent/mcp_server.py` | MCP server (FastMCP) exposing `evaluate_rules` / `get_request_context` / `search_policy` |
| `.mcp.json` | registers the server with Claude Code (cross-platform via `uv`) |
| `.claude/skills/leave-review/SKILL.md` | a Skill describing the governed review procedure |
| `.claude/agents/leave-reviewer.md` | a Subagent with a least-privilege tool allowlist |
| `agent/src/agent/graph.py` | the LangGraph agent; [`agent/README.md`](agent/README.md) lists what has been verified |

The MCP server is a thin adapter and holds no business logic — the rule engine and the
authoritative risk floor live only in the backend.

## Tech stack

**Backend** — Java 17, Spring Boot 3.5 (Web, Security, Data JPA, Validation, Actuator, Cache),
JWT via httpOnly cookie + refresh tokens, Flyway, PostgreSQL 16 + pgvector (hibernate-vector),
langchain4j (Gemini, Jina rerank), Caffeine, MapStruct, Lombok, springdoc OpenAPI.

**Frontend** — Next.js 16, React 19, TypeScript, Tailwind CSS, Zustand, TanStack Query,
React Hook Form + Zod, next-intl (en / zh-TW), Storybook.

**Agent** — Python ≥ 3.11, MCP (FastMCP), pydantic, httpx, LangGraph; managed with `uv`.

**AI providers** — Gemini (`gemini-2.5-flash-lite` review, `gemini-embedding-001` embeddings),
Ollama (`llama3.1:8b`, local fallback), Jina (`jina-reranker-v2-base-multilingual`).

## Getting started

You need JDK 17, Docker, Node.js 22 and, for the agent, [`uv`](https://docs.astral.sh/uv/).
On Windows, run the commands in Git Bash. Each step starts from the repo root.

**1. Settings** — copy the examples:

```bash
cp backend/.env.example backend/.env
cp backend/src/main/resources/application-local.properties.example backend/src/main/resources/application-local.properties
```

The database values are examples that already match each other. Fill in the two empty ones in
`application-local.properties`:

| Setting | Value |
|---|---|
| `app.jwt.secret` | the output of `openssl rand -base64 32`; the backend does not start without it |
| `app.seed-accounts.password` | a password of your choice; the demo accounts are locked until it is set |

The Gemini and Jina keys in the same file are optional.

**2. Database** (PostgreSQL 16 + pgvector):

```bash
cd backend && docker compose up -d
```

**3. Backend** — creates the tables and demo data, then keeps running on port 8081:

```bash
cd backend && ./mvnw spring-boot:run -Dspring-boot.run.profiles=local
```

**4. Frontend** — in a second terminal:

```bash
cd frontend && npm install && npm run dev
```

**5. Sign in** at <http://localhost:3000> with the password you chose for `app.seed-accounts.password`:

| Account | Role |
|---|---|
| `li.jianguo@example.com` | Employee, files leave requests |
| `huang.yating@example.com` | Employee, choose 黃雅婷 (Huang Yating) as the deputy |
| `wang.zhiwei@example.com` | Li Jianguo's manager, approves the leave |
| `admin@example.com` | Admin |

A request goes to the deputy first; the manager sees it once the deputy has accepted.

**Holidays** — the backend imports Taiwan's public holidays for this year and the next by itself, from
[TaiwanCalendar](https://github.com/ruyut/TaiwanCalendar). It needs access to `cdn.jsdelivr.net` and tries
again every 6 hours if that fails. An admin can import any year with
`POST /api/admin/holidays/import?year=2027`; requests already filed are not recalculated.

### Connecting an AI agent

With the backend running, copy the settings file and set `AGENT_PASSWORD` in `agent/.env` to the
same value as `app.seed-accounts.password`:

```bash
uv --directory agent sync
cp agent/.env.example agent/.env
```

- **Claude Code** — run `claude` from the repo root and approve the `workflow` server with `/mcp`.
- **LangGraph agent** — also set `GEMINI_API_KEY` in `agent/.env`, then review a request by its id:
  `uv --directory agent run python -m agent.run_review --request-id 1`

### Deploying

Pass the settings as environment variables instead of files:

| Variable | Value |
|---|---|
| `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD` | your database |
| `APP_JWT_SECRET` | as above |
| `APP_SEED_ACCOUNTS_PASSWORD` | as above; changing it replaces the old password at the next start and signs those accounts out |
| `APP_CORS_ALLOWED_ORIGINS` | the address people open, e.g. `https://leave.example.com`; sign-in from any other address gets 403 |
| `BACKEND_URL` (frontend) | where the frontend reaches the backend, e.g. `http://backend:8081` |

Serve the app over https, because the session cookies are `Secure`.

## Roadmap

- Save the LangGraph agent's review to the leave request; today it is only printed.
- Store agent-run traces with token / cost attribution.
- Run the scenario-based guardrail evaluation against a live model.
- A hosted demo.
