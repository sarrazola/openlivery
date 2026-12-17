"""A content filter that answers in the model's place: the request goes once
to another provider, and the filter's text never reaches a customer."""

import asyncio
import logging
from unittest.mock import AsyncMock

import pytest
from fastapi import HTTPException
from fastapi.testclient import TestClient

from app.config import get_settings
from app.services import ai as ai_service
from app.services import whatsapp as whatsapp_service
from app.services.tools import loop as tool_loop_service

CANNED = "I'm sorry, but I cannot assist with that request."
URL = "https://x/chat/completions"


def _reply(text: str, tokens: int, tool_calls: list | None = None, *, provider: str = "OpenAI", finish: str = "stop") -> dict:
    message = {"role": "assistant", "content": text}
    if tool_calls:
        message["tool_calls"] = tool_calls
    return {
        "id": "gen-1", "provider": provider,
        "choices": [{"finish_reason": finish, "native_finish_reason": finish, "message": message}],
        "usage": {"prompt_tokens": tokens, "completion_tokens": tokens},
    }


def _blocked(provider: str = "Azure") -> dict:
    return _reply(CANNED, 0, provider=provider, finish="content_filter")


def _transport(monkeypatch, *answers) -> list[dict]:
    """Answer the calls in order, and return the payloads they carried."""
    pending, calls = list(answers), []

    async def fake_post(url, headers, payload, sampling):
        calls.append(payload)
        answer = pending.pop(0)
        if isinstance(answer, Exception):
            raise answer
        return answer

    monkeypatch.setattr(ai_service, "_post_json", fake_post)
    monkeypatch.setattr(tool_loop_service, "_post_json", fake_post)
    return calls


def _complete(model: str = "openai/gpt-6-luna") -> dict:
    return asyncio.run(ai_service.post_completion(URL, {}, {"model": model, "messages": []}, {}))


def test_synthetic_reply_is_the_canned_text_without_usage():
    assert ai_service.is_synthetic_reply(_reply(CANNED, 0))
    assert not ai_service.is_synthetic_reply(_reply("Claro, con gusto.", 12))
    assert not ai_service.is_synthetic_reply(_reply("", 0))
    assert not ai_service.is_synthetic_reply(_reply("", 0, [{"type": "function", "function": {"name": "x", "arguments": "{}"}}]))
    assert not ai_service.is_synthetic_reply({"choices": []})


def test_an_answer_the_filter_cut_short_counts_as_blocked():
    assert ai_service.was_blocked(_reply("Claro, te", 12, finish="content_filter"))
    assert ai_service.was_blocked(_reply("", 0, finish="content_filter"))
    assert not ai_service.was_blocked(_reply("Claro, con gusto.", 12))
    # A model that declines in its own words did answer.
    assert not ai_service.was_blocked(_reply(CANNED, 12))
    assert not ai_service.was_blocked({"choices": []})


def test_an_ordinary_reply_is_asked_once_and_never_routed(monkeypatch):
    calls = _transport(monkeypatch, _reply("Claro, con gusto.", 12, provider="Azure"))
    assert _complete()["choices"][0]["message"]["content"] == "Claro, con gusto."
    assert len(calls) == 1 and "provider" not in calls[0]


def test_a_blocked_reply_is_asked_again_at_the_models_own_vendor(monkeypatch, caplog):
    calls = _transport(monkeypatch, _blocked(), _reply("Perfecto, el martes a las 5 está libre.", 40))
    with caplog.at_level(logging.INFO, logger="app.services.ai"):
        data = _complete()
    assert data["choices"][0]["message"]["content"].startswith("Perfecto")
    assert "provider" not in calls[0]
    assert calls[1] == {**calls[0], "provider": {"ignore": ["azure"], "order": ["openai"]}}
    assert "Blocked completion (attempt 1)" in caplog.text and "finish_reason=content_filter" in caplog.text


@pytest.mark.parametrize("model, provider, routing", [
    ("openai/gpt-6-luna", "OpenAI", {"ignore": ["openai"]}),
    ("google/gemini-3.8-flash", "Google AI Studio", {"ignore": ["google-ai-studio"]}),
    ("meta-llama/llama-4", "Azure", {"ignore": ["azure"]}),
])
def test_the_provider_that_blocked_is_the_one_left_out(monkeypatch, model, provider, routing):
    calls = _transport(monkeypatch, _blocked(provider), _reply("Hola", 9))
    _complete(model)
    assert calls[1]["provider"] == routing


def test_a_block_that_names_no_provider_repeats_the_request(monkeypatch):
    calls = _transport(monkeypatch, _blocked(provider=""), _reply("Hola", 9))
    _complete()
    assert calls[1] == calls[0]


@pytest.mark.parametrize("second", [
    _blocked("OpenAI"),
    HTTPException(status_code=502, detail="The AI provider responded with an error: No allowed providers"),
])
def test_a_second_block_is_an_error_and_never_the_filters_text(monkeypatch, second):
    calls = _transport(monkeypatch, _blocked(), second)
    with pytest.raises(ai_service.ReplyBlocked) as raised:
        _complete()
    assert len(calls) == 2 and raised.value.status_code == 502 and CANNED not in raised.value.detail


def test_a_block_after_a_tool_ran_does_not_run_it_again(monkeypatch):
    ran: list[dict] = []
    spec = tool_loop_service.ToolSpec(
        name="book", description="", input_schema={"type": "object"}, handler=lambda args: (ran.append(args), ("booked", False))[1],
    )
    call = {"id": "c1", "type": "function", "function": {"name": "book", "arguments": '{"day": "friday"}'}}
    calls = _transport(monkeypatch, _reply("", 10, [call], provider="Azure"), _blocked(), _reply("Quedó para el viernes.", 20))
    completion = asyncio.run(tool_loop_service.tool_loop("https://x", "k", "openai/gpt-6-luna", [{"role": "user", "content": "hola"}], [spec], None, None))
    assert completion.text == "Quedó para el viernes." and completion.served_by == "OpenAI"
    assert ran == [{"day": "friday"}]
    assert "provider" not in calls[1] and calls[2]["provider"]["ignore"] == ["azure"]


def _agent(client: TestClient) -> tuple[dict, dict]:
    customer = client.post("/api/clients", json={"name": "Peluditos", "is_active": True}).json()
    client.put("/api/providers/openrouter", json={"api_key": "secret"})
    agent = client.post("/api/agents", json={
        "client_id": customer["id"], "provider": "openrouter", "model": "openai/gpt-6-luna", "name": "Rocko",
        "instructions": "", "personality": "", "is_active": True,
    }).json()
    return customer, agent


def test_whatsapp_hands_a_blocked_chat_to_a_person_and_sends_nothing(authenticated_client: TestClient, monkeypatch):
    client = authenticated_client
    customer, agent = _agent(client)
    channel = client.put(f"/api/whatsapp/channels/{customer['id']}", json={"agent_id": agent["id"]}).json()
    bridge = AsyncMock(return_value={})
    monkeypatch.setattr(whatsapp_service, "bridge_command", bridge)
    _transport(monkeypatch, _blocked(), _blocked("OpenAI"))

    response = client.post(
        f"/api/internal/whatsapp/channels/{channel['id']}/inbound",
        headers={"X-Bridge-Token": get_settings().whatsapp_bridge_token},
        json={"external_message_id": "wa-1", "remote_jid": "573001112233@s.whatsapp.net", "sender_name": "Sam", "text": "¿Cuánto vale el baño?"},
    )
    assert response.status_code == 200, response.text
    assert response.json().get("reply") is None
    thread = client.get(f"/api/conversations/{response.json()['conversation_id']}").json()
    assert thread["mode"] == "human"
    assert [m["content"] for m in thread["messages"] if m["role"] == "assistant"] == []
    assert CANNED not in str(bridge.await_args_list)


def test_web_chat_hands_a_blocked_chat_to_a_person(authenticated_client: TestClient, monkeypatch):
    client = authenticated_client
    customer, agent = _agent(client)
    channel = client.put(f"/api/webchat/channels/{customer['id']}", json={"agent_id": agent["id"], "greeting": "Hi!", "color": "#075985", "is_enabled": True}).json()
    _transport(monkeypatch, _blocked(), _blocked("OpenAI"))
    answer = client.post(f"/api/widget/{channel['public_id']}/messages", json={"session_id": "visitor-session-1", "content": "Color negro"})
    assert answer.status_code == 200, answer.text
    assert answer.json()["mode"] == "human" and answer.json()["reply"] is None


def test_the_playground_says_the_message_was_blocked(authenticated_client: TestClient, monkeypatch):
    client = authenticated_client
    _, agent = _agent(client)
    conversation = client.post("/api/conversations", json={"agent_id": agent["id"]}).json()
    _transport(monkeypatch, _blocked(), _blocked("OpenAI"))
    answer = client.post(f"/api/conversations/{conversation['id']}/messages", json={"content": "Color negro"})
    assert answer.status_code == 502 and "content filter blocked" in answer.json()["detail"]
