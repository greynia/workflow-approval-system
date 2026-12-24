"""The agent's default backend URL has to match the port the backend really listens on."""

import re
from pathlib import Path

from agent.config import Settings

REPO_ROOT = Path(__file__).resolve().parents[2]


def _backend_port() -> str:
    properties = REPO_ROOT / "backend/src/main/resources/application.properties"
    match = re.search(r"^server\.port=(\d+)", properties.read_text(encoding="utf-8"), re.MULTILINE)
    assert match, "server.port not found"
    return match.group(1)


def test_default_backend_url_uses_the_backend_port():
    default = Settings.model_fields["backend_base_url"].default
    assert default == f"http://localhost:{_backend_port()}"


def test_env_example_uses_the_backend_port():
    example = (REPO_ROOT / "agent/.env.example").read_text(encoding="utf-8")
    assert f"BACKEND_BASE_URL=http://localhost:{_backend_port()}" in example.splitlines()
