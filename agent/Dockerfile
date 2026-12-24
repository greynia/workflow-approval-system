# syntax=docker/dockerfile:1

# Same base and layering as the MCP servers in enterprise-agent-platform, so the
# two projects' images stay readable side by side. python3.11 matches the
# requires-python floor that CI pins.
FROM ghcr.io/astral-sh/uv:python3.11-bookworm-slim
WORKDIR /app

ENV UV_COMPILE_BYTECODE=1 \
    UV_LINK_MODE=copy \
    PYTHONUNBUFFERED=1

# Dependencies first, project second: editing agent code does not invalidate the
# dependency layer. --no-dev leaves pytest/ruff/mypy out of the runtime image.
COPY pyproject.toml uv.lock ./
RUN uv sync --frozen --no-install-project --no-dev

COPY src ./src
RUN uv sync --frozen --no-dev

RUN useradd --system --uid 1001 --no-create-home agent \
 && chown -R agent:agent /app
USER agent

# Head A: the governed FastMCP server, which speaks stdio and is the part that
# actually works today. run_review (Head B) is deliberately not the entrypoint —
# graph.py still raises NotImplementedError.
#
# stdio means the container needs an attached stdin:
#   docker run --rm -i -e AGENT_PASSWORD=... -e BACKEND_BASE_URL=... <image>
CMD ["uv", "run", "--no-sync", "python", "-m", "agent.mcp_server"]
