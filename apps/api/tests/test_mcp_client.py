import asyncio
from contextlib import asynccontextmanager
from types import SimpleNamespace
from unittest.mock import AsyncMock

import pytest
from mcp.types import CallToolResult, TextContent

from app.services.tools import mcp_client


@pytest.mark.parametrize(
    "result, expected_text, expected_error",
    [
        (CallToolResult(content=[], structuredContent={"count": 0}), '{"count": 0}', False),
        (CallToolResult(content=[], structuredContent={}), "{}", False),
        (CallToolResult(content=[TextContent(type="text", text="  ")],
                        structuredContent={"name": "Café"}), '{"name": "Café"}', False),
        (CallToolResult(content=[TextContent(type="text", text="original")],
                        structuredContent={"ignored": True}), "original", False),
        (CallToolResult(content=[]), "(empty result)", False),
        (CallToolResult(content=[], structuredContent={"error": "denied"},
                        isError=True), '{"error": "denied"}', True),
    ],
)
def test_call_mcp_tool_structured_content(monkeypatch, result, expected_text, expected_error):
    call = AsyncMock(return_value=result)

    @asynccontextmanager
    async def fake_session(url, transport, headers):
        yield SimpleNamespace(call_tool=call)

    monkeypatch.setattr(mcp_client, "open_mcp_session", fake_session)
    tool = SimpleNamespace(encrypted_headers=None, url="https://mcp.example.test/mcp",
                           transport="streamable_http")

    assert asyncio.run(mcp_client.call_mcp_tool(tool, "list_items", {})) == (
        expected_text, expected_error
    )
    call.assert_awaited_once_with("list_items", {})
