# 請假審核系統（Workflow Approval System）

[English](README.md) | 繁體中文

一個帶有「受治理 AI 審核層」的請假簽核平台。員工送出請假申請、主管簽核，AI 審核員產出一份風險評估
供主管參考。AI 只負責建議——風險底線由確定性規則引擎掌握——並將同一組受治理的後端工具透過
**Model Context Protocol (MCP)** 開放給 AI agent 使用。

**技術棧：** Java 17 · Spring Boot 3.5 · PostgreSQL 16 + pgvector · Next.js 16 / React 19 ·
Python (FastMCP, LangGraph) · Gemini · Ollama · Jina Rerank

## 功能

- **請假簽核流程**——多層簽核鏈、代理人與抽單流程、請假額度與假日行事曆處理、角色權限
  （員工／主管／管理者）與操作稽核日誌。
- **AI 審核管線**——確定性規則引擎標記風險並設定底線；以 RAG 檢索相關公司規章；LLM 產出附政策
  引用的摘要、風險等級與建議。
- **確定性安全護欄**——最終風險為 `max(LLM, 規則底線)`，模型只能往上加風險、無法調降；被標記
  風險的假單，不論申請人在原因欄寫什麼都不會建議核准；最終決策保留給人類主管。
- **以 MCP 將工具開放給 AI agent**——受治理的後端工具以 MCP server 發布，並透過 Skill 與最小權限
  Subagent 接進 Claude Code。agent 的每次呼叫都以專用 `AI_AGENT` 服務帳號執行並留稽核。
- **LangGraph agent**——以 Python 自建的 agent，使用同一組 MCP 工具審核假單。規則評估與風險底線是
  模型前後的固定節點，模型低估風險、逾時或出錯時，結果仍不會低於規則。
- **韌性與可觀測性**——多 provider fallback（Gemini → Ollama → 純規則）；逐筆記錄 provider、token
  用量、延遲、失敗與 prompt 版本。

## 架構

```
Next.js 前端
      │  REST + JWT（httpOnly cookie）
Spring Boot 後端   — 六角架構：api / application / domain / infrastructure
  • 規則引擎 + Policy RAG（pgvector）+ LLM 審核 + 確定性 floor
  • 受治理、唯讀的 AI 端點（限 AI_AGENT / ADMIN，全程稽核）：
        GET /api/ai/requests/{id}/context
        GET /api/ai/requests/{id}/rule-evaluation      ← 權威風險底線
        GET /api/ai/policy-search
      ▲
      │  HTTP（以 ai-agent@system.local 登入）
MCP server（Python / FastMCP）   — 3 個工具，薄協定轉接層
      ▲
      │  MCP（stdio）
Claude Code   — leave-review Skill + leave-reviewer Subagent
LangGraph agent   — evaluate_rules → agent → enforce_floor → submit
```

## AI 審核流程

請假單建立後，會跑一條非同步管線：

1. **組裝**申請人與請假脈絡。
2. **規則引擎**產出 hard-rule flags 與風險底線（如頻繁請假、新進員工長假、長天數）。
3. **Policy RAG**（命中 flag 才跑）——查詢向量化（`gemini-embedding-001`，768 維）→ pgvector
   餘弦搜尋 → 可選 Jina rerank → 取前 k 條規章。
4. **LLM** 依檢索到的規章產出摘要／風險／建議／引用。
5. **夾制底線**——`final = max(LLM, floor)`；風險高於 `LOW` 時，`APPROVE` 改為 `REVIEW_CAREFULLY`。
6. **落地保存**並附完整 provenance。

LLM 不可用時，審核降級為純規則結果，簽核流程不會卡在 AI 可用性上。

## 將工具接給 AI agent（MCP）

上述三個唯讀端點由 MCP server（`agent/`）包裝，任何支援 MCP 的 agent 都能當工具呼叫：

| 檔案 | 用途 |
|---|---|
| `agent/src/agent/mcp_server.py` | MCP server（FastMCP），對外提供 `evaluate_rules` / `get_request_context` / `search_policy` |
| `.mcp.json` | 把 server 註冊進 Claude Code（用 `uv` 跨平台） |
| `.claude/skills/leave-review/SKILL.md` | 描述受治理審核流程的 Skill |
| `.claude/agents/leave-reviewer.md` | 採最小權限工具 allowlist 的 Subagent |
| `agent/src/agent/graph.py` | LangGraph agent；哪些部分已驗證，列在 [`agent/README.md`](agent/README.md) |

MCP server 是薄轉接層、不含任何業務邏輯——規則引擎與權威風險底線只存在於後端。

## 技術棧

**後端** — Java 17、Spring Boot 3.5（Web、Security、Data JPA、Validation、Actuator、Cache）、
JWT（httpOnly cookie）+ refresh token、Flyway、PostgreSQL 16 + pgvector（hibernate-vector）、
langchain4j（Gemini、Jina rerank）、Caffeine、MapStruct、Lombok、springdoc OpenAPI。

**前端** — Next.js 16、React 19、TypeScript、Tailwind CSS、Zustand、TanStack Query、
React Hook Form + Zod、next-intl（en / zh-TW）、Storybook。

**Agent** — Python ≥ 3.11、MCP（FastMCP）、pydantic、httpx、LangGraph；以 `uv` 管理。

**AI providers** — Gemini（`gemini-2.5-flash-lite` 審核、`gemini-embedding-001` embedding）、
Ollama（`llama3.1:8b`，本地 fallback）、Jina（`jina-reranker-v2-base-multilingual`）。

## 快速開始

需要 JDK 17、Docker、Node.js 22；要用 agent 的話，另外安裝 [`uv`](https://docs.astral.sh/uv/)。
Windows 請在 Git Bash 執行。每個步驟都從 repo 根目錄開始。

**1. 設定**——複製範例檔：

```bash
cp backend/.env.example backend/.env
cp backend/src/main/resources/application-local.properties.example backend/src/main/resources/application-local.properties
```

資料庫的值是範例，兩個檔案已經互相對應，可以直接使用。只要填 `application-local.properties` 裡
空白的兩項：

| 設定 | 值 |
|---|---|
| `app.jwt.secret` | `openssl rand -base64 32` 的輸出；沒填後端不會啟動 |
| `app.seed-accounts.password` | 自訂一組密碼；沒填的話示範帳號都是鎖住的 |

同一個檔案裡的 Gemini 與 Jina key 可以不填。

**2. 資料庫**（PostgreSQL 16 + pgvector）：

```bash
cd backend && docker compose up -d
```

**3. 後端**——會自動建立資料表與示範資料，並持續在 port 8081 執行：

```bash
cd backend && ./mvnw spring-boot:run -Dspring-boot.run.profiles=local
```

**4. 前端**——開第二個終端機：

```bash
cd frontend && npm install && npm run dev
```

**5. 登入** <http://localhost:3000>，密碼就是你填的 `app.seed-accounts.password`：

| 帳號 | 角色 |
|---|---|
| `li.jianguo@example.com` | 員工，送出請假申請 |
| `huang.yating@example.com` | 員工黃雅婷，送單時選為代理人 |
| `wang.zhiwei@example.com` | 李建國的主管王志偉，負責簽核 |
| `admin@example.com` | 管理者 |

假單會先給代理人確認，代理人同意後，主管才看得到。

**假日**——後端會自動匯入今年和明年的台灣國定假日，資料來自
[TaiwanCalendar](https://github.com/ruyut/TaiwanCalendar)。後端要能連到 `cdn.jsdelivr.net`，失敗時每 6 小時
重試一次。管理者也可以用 `POST /api/admin/holidays/import?year=2027` 匯入任何年度；已送出的假單不會重新計算。

### 接上 AI agent

後端執行時，複製設定檔，並把 `agent/.env` 的 `AGENT_PASSWORD` 設成與 `app.seed-accounts.password`
相同的值：

```bash
uv --directory agent sync
cp agent/.env.example agent/.env
```

- **Claude Code**——在 repo 根目錄執行 `claude`，用 `/mcp` 核准 `workflow`。
- **LangGraph agent**——在 `agent/.env` 再填 `GEMINI_API_KEY`，然後指定假單編號審核：
  `uv --directory agent run python -m agent.run_review --request-id 1`

### 部署

改用環境變數傳入設定，不使用設定檔：

| 變數 | 值 |
|---|---|
| `SPRING_DATASOURCE_URL`、`SPRING_DATASOURCE_USERNAME`、`SPRING_DATASOURCE_PASSWORD` | 你的資料庫 |
| `APP_JWT_SECRET` | 同上 |
| `APP_SEED_ACCOUNTS_PASSWORD` | 同上；改掉它再重啟，舊密碼就會失效，這些帳號也會被登出 |
| `APP_CORS_ALLOWED_ORIGINS` | 使用者開啟的網址，例如 `https://leave.example.com`；從其他網址登入會得到 403 |
| `BACKEND_URL`（前端） | 前端連到後端的位址，例如 `http://backend:8081` |

請以 https 提供服務，因為登入 cookie 帶有 `Secure`。

## Roadmap

- 把 LangGraph agent 的審核結果寫回假單；目前只會印出來。
- 保存 agent 執行鏈追蹤與 token／成本歸戶。
- 用真實模型跑場景化的 guardrail 評測。
- 線上 demo。
