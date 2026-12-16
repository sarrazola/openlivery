"""Execute a user-defined HTTP tool with LLM-provided arguments.

Never raises: every failure becomes text handed back to the LLM so a broken
tool does not break the chat.
"""

import json
from urllib.parse import quote, urlparse

import httpx

from ...models import AgentTool
from ...security import decrypt_secret
from ..outbound_url import refusal
from ..tool_files import ToolFile, extract_tool_files
from .specs import path_placeholders

MAX_RESPONSE_CHARS = 100_000


async def execute_http_tool(tool: AgentTool, args: dict) -> tuple[str, bool, list[ToolFile]]:
    """Run the tool and return (result_text, is_error, files).

    ``files`` are any file the response carried (a PDF, an image): their bytes are
    stripped from ``result_text`` so they never reach the model, and the caller
    delivers them as channel attachments instead.
    """
    url = tool.url
    for name in path_placeholders(tool.url):
        if name not in args:
            return f"Error: missing required path parameter '{name}'", True, []
        url = url.replace("{" + name + "}", quote(str(args[name]), safe=""))

    blocked = _blocked_reason(url)
    if blocked:
        return blocked, True, []

    query_names = {param.get("name") for param in tool.query_params or []}
    params = {key: value for key, value in args.items() if key in query_names}
    body_names = {param.get("name") for param in tool.body_params or []}
    body = {key: value for key, value in args.items() if key in body_names}

    headers = {}
    if tool.encrypted_headers:
        try:
            headers = json.loads(decrypt_secret(tool.encrypted_headers))
        except Exception:
            return "Error: the tool's stored headers could not be decrypted", True, []

    request: dict = {"params": params or None, "headers": headers or None}
    if tool.http_method in ("POST", "PUT", "PATCH"):
        request["json"] = body

    try:
        async with httpx.AsyncClient(timeout=tool.timeout_seconds, follow_redirects=False) as client:
            response = await client.request(tool.http_method, url, **request)
    except httpx.HTTPError as exc:
        return f"Error: the request failed ({type(exc).__name__})", True, []

    content_type = response.headers.get("content-type", "")
    # Pull any file out before the body is turned into model-visible text, so its
    # bytes never enter the tool result the LLM reads.
    text, files = extract_tool_files(response.status_code, content_type, response.content, response.text)
    if len(text) > MAX_RESPONSE_CHARS:
        text = text[:MAX_RESPONSE_CHARS] + "... [truncated]"
    # Redirects (3xx) count as failures: they are never followed, so the data
    # was not retrieved.
    return f"HTTP {response.status_code}: {text}", response.status_code >= 300, files


def _blocked_reason(url: str) -> str | None:
    reason = refusal(url)
    if reason == "private":
        return "Error: the tool URL resolves to a private or reserved address, which is not allowed"
    if reason == "unresolved":
        return f"Error: could not resolve host '{urlparse(url).hostname}'"
    return "Error: invalid URL" if reason else None
