"""BackendClient must stay logged in although the backend marks its cookies Secure."""

import httpx

from agent.backend_client import BackendClient
from agent.config import Settings


def _client(handler) -> BackendClient:
    client = BackendClient(Settings(backend_base_url="http://localhost:8081", agent_password="x"))
    client._client = httpx.Client(
        base_url="http://localhost:8081", transport=httpx.MockTransport(handler)
    )
    return client


def test_token_from_a_secure_cookie_is_sent_over_plain_http():
    def handler(request: httpx.Request) -> httpx.Response:
        if request.url.path == "/api/auth/login":
            cookie = "workflow-token=jwt-1; Path=/; Secure; HttpOnly; SameSite=Lax"
            return httpx.Response(200, headers={"set-cookie": cookie}, json={})
        if request.headers.get("authorization") == "Bearer jwt-1":
            return httpx.Response(200, json={"ok": True})
        return httpx.Response(401)

    with _client(handler) as client:
        assert client.get_request_context(1) == {"ok": True}


def test_an_expired_token_is_replaced_after_logging_in_again():
    issued = iter(["jwt-old", "jwt-new"])

    def handler(request: httpx.Request) -> httpx.Response:
        if request.url.path == "/api/auth/login":
            cookie = f"workflow-token={next(issued)}; Path=/; Secure; HttpOnly"
            return httpx.Response(200, headers={"set-cookie": cookie}, json={})
        if request.headers.get("authorization") == "Bearer jwt-new":
            return httpx.Response(200, json={"ok": True})
        return httpx.Response(401)

    with _client(handler) as client:
        assert client.get_request_context(1) == {"ok": True}
