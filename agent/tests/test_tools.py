"""The MCP server the review starts must talk to the backend the review was configured with."""

import asyncio
import json
import threading
from http.server import BaseHTTPRequestHandler, HTTPServer

import pytest

from agent.config import get_settings
from agent.tools import open_agent_tools


@pytest.fixture
def backend():
    """A tiny backend on a free port that records the logins it receives."""

    class Handler(BaseHTTPRequestHandler):
        def do_POST(self):
            body = self.rfile.read(int(self.headers["Content-Length"]))
            self.server.logins.append(json.loads(body))
            self._reply({}, cookie="workflow-token=jwt-1; Path=/; Secure; HttpOnly")

        def do_GET(self):
            self._reply({"served": self.path})

        def _reply(self, payload, cookie=None):
            self.send_response(200)
            self.send_header("Content-Type", "application/json")
            if cookie:
                self.send_header("Set-Cookie", cookie)
            self.end_headers()
            self.wfile.write(json.dumps(payload).encode())

        def log_message(self, *args):
            pass

    server = HTTPServer(("127.0.0.1", 0), Handler)
    server.logins = []
    threading.Thread(target=server.serve_forever, daemon=True).start()
    yield server
    server.shutdown()
    server.server_close()


@pytest.fixture
def configured(monkeypatch, backend):
    """Configuration that exists only as environment variables, as in a container."""
    monkeypatch.setenv("BACKEND_BASE_URL", f"http://127.0.0.1:{backend.server_port}")
    monkeypatch.setenv("AGENT_PASSWORD", "from-the-environment")
    get_settings.cache_clear()
    yield
    get_settings.cache_clear()


def test_tools_reach_the_configured_backend(backend, configured):
    async def call_tool() -> str:
        async with open_agent_tools() as tools:
            tool = next(tool for tool in tools if tool.name == "get_request_context")
            return str(await tool.ainvoke({"request_id": 7}))

    assert "/api/ai/requests/7/context" in asyncio.run(call_tool())
    assert [login["password"] for login in backend.logins] == ["from-the-environment"]
