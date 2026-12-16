"""A resolved conversation is posted to the address its client configured."""

import asyncio
import json
import uuid
from datetime import timedelta

import httpx
import pytest
from fastapi.testclient import TestClient
from sqlalchemy import select

from app.database import SessionLocal
from app.models import (
    Client,
    Contact,
    ContactIdentity,
    ContactTag,
    Conversation,
    ConversationWebhookDelivery,
    Message,
    PhoneCall,
    now_utc,
)
from app.services import conversation_webhooks as service
from app.services.conversation_record import conversation_record, sample_record
from app.services.conversation_state import record_activity, resolve_idle_ai_conversations, set_archived, set_status

URL = "https://crm.example.com/hooks/openlivery"
AD = {"source_type": "ad", "source_id": "120211", "source_url": "https://fb.me/x", "headline": "Spring sale",
      "body": "Write to us", "media_type": "image", "ctwa_clid": "AfQ3x"}


class Receiver:
    """The other system: keeps what it was sent and answers ``status``."""

    def __init__(self):
        self.requests: list[httpx.Request] = []
        self.status = 200

    def handle(self, request: httpx.Request) -> httpx.Response:
        self.requests.append(request)
        if isinstance(self.status, Exception):
            raise self.status
        return httpx.Response(self.status)

    @property
    def bodies(self) -> list[dict]:
        return [json.loads(request.content) for request in self.requests]


@pytest.fixture
def receiver(monkeypatch):
    receiver = Receiver()
    real = httpx.AsyncClient

    def client(**kwargs):
        assert kwargs.get("follow_redirects") is False
        return real(transport=httpx.MockTransport(receiver.handle), **kwargs)

    monkeypatch.setattr(service.httpx, "AsyncClient", client)
    monkeypatch.setattr(service, "refusal", lambda _url: None)
    return receiver


@pytest.fixture
def setup(authenticated_client: TestClient):
    client = authenticated_client
    customer = client.post("/api/clients", json={"name": "Dental", "is_active": True}).json()
    agent = client.post("/api/agents", json={
        "client_id": customer["id"], "name": "Front desk", "instructions": "", "personality": "", "model": "", "is_active": True,
    }).json()
    return client, customer, agent


def _path(customer: dict) -> str:
    return f"/api/clients/{customer['id']}/conversation-webhook"


def _save(client: TestClient, customer: dict, **body) -> dict:
    saved = client.put(_path(customer), json={"url": URL, **body})
    assert saved.status_code == 200, saved.text
    return saved.json()


def _open(customer: dict, agent: dict, *, channel: str = "whatsapp_cloud", first: str = "visitor", **fields) -> uuid.UUID:
    """An open conversation with one exchange, from a contact with everything filled in."""
    with SessionLocal() as db:
        owner = db.get(Client, uuid.UUID(customer["id"]))
        contact = Contact(client_id=owner.id, name="Ana", whatsapp_contact_name="Anita", phone=f"57300{uuid.uuid4().int % 10**7:07d}",
                          email="ana@example.com", notes="Prefers mornings", attributes={"city": "Bogota"})
        contact.tags = [ContactTag(client_id=owner.id, name=f"VIP {uuid.uuid4().hex[:4]}", color="#22c55e")]
        db.add(contact)
        db.flush()
        started = now_utc() - timedelta(minutes=10)
        conversation = Conversation(
            agency_id=owner.agency_id, client_id=owner.id, agent_id=uuid.UUID(agent["id"]), channel=channel, mode="ai",
            contact_id=contact.id, contact_name="Ana", created_at=started, first_reply_at=started + timedelta(seconds=8), **fields,
        )
        db.add(conversation)
        db.flush()
        db.add_all([
            Message(conversation_id=conversation.id, role="user" if first == "visitor" else "assistant", content="A private question",
                    sender_type=first, created_at=started),
            Message(conversation_id=conversation.id, role="assistant", content="Booked!", sender_type="ai",
                    created_at=started + timedelta(seconds=8), tool_calls=[
                        {"name": "book", "arguments": {"date": "2030-01-15"}, "result_preview": "internal", "is_error": False},
                        {"name": "save_contact_field", "arguments": {"field": "city"}, "result_preview": "", "is_error": False},
                    ]),
        ])
        db.commit()
        return conversation.id


def _close(conversation_id: uuid.UUID, actor: str | None = "Sam") -> None:
    with SessionLocal() as db:
        set_status(db, db.get(Conversation, conversation_id), "resolved", actor=actor)
        db.commit()


def _deliver(*, after: timedelta = timedelta()) -> int:
    """One pass of the worker, with everything waiting made due ``after`` from now on."""
    with SessionLocal() as db:
        for row in db.scalars(select(ConversationWebhookDelivery).where(ConversationWebhookDelivery.next_attempt_at.is_not(None))):
            row.next_attempt_at = now_utc() + after
        db.commit()
        return asyncio.run(service.deliver_due(db))


def _deliveries() -> list[ConversationWebhookDelivery]:
    with SessionLocal() as db:
        return list(db.scalars(select(ConversationWebhookDelivery).order_by(ConversationWebhookDelivery.created_at)))


def test_the_agency_configures_one_address_per_client(setup, receiver):
    client, customer, _agent = setup
    assert client.get(_path(customer)).json() is None
    for bad in ("", "crm.example.com/hook", "ftp://crm.example.com", "https://"):
        assert client.put(_path(customer), json={"url": bad}).status_code == 422

    created = _save(client, customer)
    assert created == {"url": URL, "is_enabled": True, "has_headers": False, "last_delivery": None}
    assert _save(client, customer, url="https://other.example.com/in")["url"] == "https://other.example.com/in"

    assert client.delete(_path(customer)).status_code == 204
    assert client.get(_path(customer)).json() is None
    for call in (client.delete(_path(customer)), client.post(f"{_path(customer)}/test")):
        assert call.status_code == 404
    client.cookies.clear()
    assert client.get(_path(customer)).status_code == 401


def test_the_test_button_posts_a_sample(setup, receiver):
    client, customer, _agent = setup
    client.post(f"/api/clients/{customer['id']}/contact-fields", json={"key": "city", "label": "City", "kind": "text", "description": "Where they live"})
    _save(client, customer)
    assert client.post(f"{_path(customer)}/test").json() == {"ok": True, "error": None}
    request, body = receiver.requests[0], receiver.bodies[0]
    assert request.headers["content-type"] == "application/json" and "authorization" not in request.headers
    assert body["test"] is True and body["event"] == "conversation.resolved"
    assert body["client"]["name"] == "Dental" and "city" in body["contact"]["fields"]

    receiver.status = 404
    assert client.post(f"{_path(customer)}/test").json() == {"ok": False, "error": "http_404"}
    receiver.status = httpx.ConnectTimeout("slow")
    assert client.post(f"{_path(customer)}/test").json()["error"] == "timeout"
    receiver.status = httpx.ConnectError("refused")
    assert client.post(f"{_path(customer)}/test").json()["error"] == "unreachable"
    # The same document, to read and map without sending it.
    sample = client.get(f"{_path(customer)}/sample").json()
    assert sample["contact"] == {**body["contact"], "created_at": sample["contact"]["created_at"]} and sample["test"] is True
    # A test is not a delivery: nothing is queued or kept about it.
    assert _deliveries() == []


def test_the_other_systems_authentication_goes_with_every_call(setup, receiver):
    client, customer, _agent = setup
    saved = _save(client, customer, headers={"X-Api-Key": " their-key ", "X-Team": "sales"})
    assert saved["has_headers"] and "their-key" not in json.dumps(saved)
    client.post(f"{_path(customer)}/test")
    assert (receiver.requests[0].headers["x-api-key"], receiver.requests[0].headers["x-team"]) == ("their-key", "sales")

    # Left out, they stay; an empty set removes them.
    assert _save(client, customer, url="https://other.example.com/in")["has_headers"]
    assert not _save(client, customer, headers={})["has_headers"]
    client.post(f"{_path(customer)}/test")
    assert "x-api-key" not in receiver.requests[1].headers

    # What a request could not carry, or that would break it, is refused on save.
    for bad in ({"": "x"}, {"X Key": "x"}, {"X-Key": "a\nb"}, {"X-Key": "clave-ñ"}, {"X-Key": ""}, {"Host": "evil.example.com"}):
        assert client.put(_path(customer), json={"url": URL, "headers": bad}).status_code == 422, bad


def test_a_resolved_conversation_is_sent_whole(setup, receiver):
    client, customer, agent = setup
    client.post(f"/api/clients/{customer['id']}/contact-fields", json={"key": "city", "label": "City", "kind": "text", "description": "Where they live"})
    client.post(f"/api/clients/{customer['id']}/contact-fields", json={"key": "budget", "label": "Budget", "kind": "text", "description": "What they spend"})
    _save(client, customer, headers={"Authorization": "Bearer their-token"})
    conversation_id = _open(customer, agent, acquisition=AD)
    with SessionLocal() as db:
        conversation = db.get(Conversation, conversation_id)
        db.add(ContactIdentity(client_id=conversation.client_id, contact_id=conversation.contact_id, provider="instagram",
                               external_account_id="1", external_user_id="ig-9", username="ana.ig"))
        record_activity(db, conversation, "escalated", actor="Front desk", details={"target": "Sales", "reason": "Wants a quote"})
        db.commit()
    _close(conversation_id)
    assert _deliver() == 1

    assert receiver.requests[0].headers["authorization"] == "Bearer their-token"
    body = receiver.bodies[0]
    assert (body["event"], body["test"]) == ("conversation.resolved", False)
    assert body["id"] == str(_deliveries()[0].id)
    assert body["client"]["name"] == "Dental" and body["agent"]["name"] == "Front desk"

    contact = body["contact"]
    assert contact["phone"].startswith("+57300") and contact["email"] == "ana@example.com" and contact["notes"] == "Prefers mornings"
    # Every field the client defined is there, answered or not.
    assert contact["fields"] == {"city": "Bogota", "budget": None}
    assert contact["identities"] == [{"channel": "instagram", "user_id": "ig-9", "username": "ana.ig"}]
    assert contact["tags"] and contact["is_blocked"] is False

    case = body["conversation"]
    assert case["id"] == str(conversation_id) and case["status"] == "resolved" and case["channel"] == "whatsapp_cloud"
    assert (case["started_by"], case["handled_by"], case["first_reply_seconds"]) == ("contact", "ai", 8)
    assert case["messages"] == {"contact": 1, "ai": 1, "human": 0} and case["duration_seconds"] >= 600
    assert case["started_at"].endswith("Z")

    assert body["resolution"]["by"] == "person" and body["resolution"]["name"] == "Sam"
    assert body["acquisition"] == {
        "platform": "meta", "type": "ad", "id": "120211", "title": "Spring sale", "text": "Write to us",
        "url": "https://fb.me/x", "media_type": "image", "click_id": {"name": "ctwa_clid", "value": "AfQ3x"},
    }
    assert [event["event"] for event in body["timeline"]] == ["escalated", "resolved"]
    assert body["timeline"][0]["details"] == {"target": "Sales", "reason": "Wants a quote"}
    # What the agent did, without its own controls or the tool's answer.
    assert [(a["name"], a["arguments"], a["ok"]) for a in body["actions"]] == [("book", {"date": "2030-01-15"}, True)]
    assert body["call"] is None

    # Properties, never content.
    raw = receiver.requests[0].content.decode()
    assert "A private question" not in raw and "Booked!" not in raw and "internal" not in raw


def test_the_phone_is_sent_in_international_form(setup, receiver):
    client, customer, agent = setup
    _save(client, customer)
    for channel, stored in (("whatsapp_cloud", "5217206934595"), ("instagram", "573009998877"), ("widget", "3001234567")):
        conversation_id = _open(customer, agent, channel=channel)
        with SessionLocal() as db:
            db.get(Conversation, conversation_id).contact.phone = stored
            db.commit()
        _close(conversation_id)
    _deliver()
    # A number without its country code cannot be completed, so it goes as it was saved.
    assert {body["contact"]["phone"] for body in receiver.bodies} == {"+527206934595", "+573009998877", "3001234567"}


def test_every_ending_is_sent_once(setup, receiver):
    client, customer, agent = setup
    _save(client, customer)
    idle, archived, kept_open = (_open(customer, agent) for _ in range(3))
    with SessionLocal() as db:
        for message in db.scalars(select(Message).where(Message.conversation_id == idle)):
            message.created_at -= timedelta(hours=30)
        db.commit()
        assert resolve_idle_ai_conversations(db, hours=24) == 1
        set_archived(db, db.get(Conversation, archived), True, actor="Sam")
        db.commit()
    _close(archived)  # already resolved: no second delivery
    assert _deliver() == 2
    sent = {body["conversation"]["id"]: body["resolution"]["by"] for body in receiver.bodies}
    assert sent == {str(idle): "inactivity", str(archived): "person"}
    assert str(kept_open) not in sent
    assert _deliver() == 0 and len(receiver.requests) == 2


def test_a_case_the_business_opened_says_so(setup, receiver):
    client, customer, agent = setup
    _save(client, customer)
    _close(_open(customer, agent, first="human"))
    _deliver()
    case = receiver.bodies[0]["conversation"]
    assert case["started_by"] == "business" and case["handled_by"] == "human"


def test_a_call_carries_its_own_facts(setup, receiver):
    client, customer, agent = setup
    _save(client, customer)
    conversation_id = _open(customer, agent, channel="phone", first="ai")
    with SessionLocal() as db:
        db.add(PhoneCall(conversation_id=conversation_id, external_call_id="call-1", duration_seconds=95,
                         end_reason="client hung up", summary="Asked for prices", cost_usd=0.42))
        db.commit()
    _close(conversation_id, actor="Front desk")
    _deliver()
    body = receiver.bodies[0]
    assert body["call"]["duration_seconds"] == 95 and body["call"]["summary"] == "Asked for prices"
    assert body["resolution"]["by"] == "call_ended" and body["conversation"]["started_by"] == "contact"
    assert "0.42" not in receiver.requests[0].content.decode()


def test_a_conversation_waits_for_its_closing_task(setup, receiver):
    client, customer, agent = setup
    _save(client, customer)
    _close(_open(customer, agent))
    with SessionLocal() as db:
        assert asyncio.run(service.deliver_due(db)) == 0
    assert _deliveries()[0].next_attempt_at > now_utc()


def test_a_failed_delivery_is_retried_and_then_given_up_on(setup, receiver):
    client, customer, agent = setup
    _save(client, customer)
    _close(_open(customer, agent))
    receiver.status = 503
    _deliver()
    row = _deliveries()[0]
    assert (row.status, row.attempts, row.error) == ("pending", 1, "http_503") and row.next_attempt_at > now_utc()
    shown = client.get(_path(customer)).json()["last_delivery"]
    assert shown["status"] == "pending" and shown["error"] == "http_503" and shown["next_attempt_at"]

    # Back up: the same delivery goes through, under the same id.
    receiver.status = 204
    _deliver()
    assert _deliveries()[0].status == "delivered" and _deliveries()[0].error is None
    assert receiver.bodies[0]["id"] == receiver.bodies[1]["id"]
    assert client.get(_path(customer)).json()["last_delivery"]["status"] == "delivered"

    _close(_open(customer, agent))
    receiver.status = 302  # a redirect is not followed, so nothing was delivered
    for _ in range(len(service.RETRY_DELAYS) + 1):
        assert _deliver() == 1
    row = _deliveries()[-1]
    assert (row.status, row.next_attempt_at, row.error) == ("failed", None, "http_302")
    assert _deliver() == 0


def test_one_unreadable_conversation_does_not_stop_the_rest(setup, receiver, monkeypatch):
    client, customer, agent = setup
    _save(client, customer)
    broken, fine = _open(customer, agent), _open(customer, agent)
    _close(broken)
    _close(fine)

    def build(db, conversation):
        if conversation.id == broken:
            raise ValueError("unexpected")
        return conversation_record(db, conversation)

    monkeypatch.setattr(service, "conversation_record", build)
    assert _deliver() == 2
    assert [body["conversation"]["id"] for body in receiver.bodies] == [str(fine)]
    assert {row.conversation_id: row.status for row in _deliveries()} == {broken: "pending", fine: "delivered"}


def test_nothing_is_sent_without_a_webhook_or_while_it_is_off(setup, receiver):
    client, customer, agent = setup
    _close(_open(customer, agent))
    assert _deliveries() == []

    _save(client, customer)
    _close(_open(customer, agent))
    assert len(_deliveries()) == 1
    # Off drops what was waiting, and what closes meanwhile is not kept for later.
    _save(client, customer, is_enabled=False)
    _close(_open(customer, agent))
    assert _deliveries() == []
    _save(client, customer)
    assert _deliver() == 0 and receiver.requests == []

    # The playground is the agency trying its own agent.
    _close(_open(customer, agent, channel="playground"))
    assert _deliveries() == []


def test_a_deleted_conversation_or_webhook_leaves_nothing_to_send(setup, receiver):
    client, customer, agent = setup
    _save(client, customer)
    gone, kept = _open(customer, agent), _open(customer, agent)
    _close(gone)
    _close(kept)
    with SessionLocal() as db:
        db.delete(db.get(Conversation, gone))
        db.commit()
    _deliver()
    assert [body["conversation"]["id"] for body in receiver.bodies] == [str(kept)]
    assert client.delete(_path(customer)).status_code == 204
    assert _deliveries() == []


def test_the_time_limit_covers_the_whole_exchange(setup, monkeypatch):
    """A server that keeps the connection busy without answering is cut off too."""
    client, customer, _agent = setup
    _save(client, customer)
    real = httpx.AsyncClient

    async def drip(_request: httpx.Request) -> httpx.Response:
        await asyncio.sleep(5)
        return httpx.Response(200)

    monkeypatch.setattr(service.httpx, "AsyncClient", lambda **kwargs: real(transport=httpx.MockTransport(drip), **kwargs))
    monkeypatch.setattr(service, "refusal", lambda _url: None)
    monkeypatch.setattr(service, "TIMEOUT_SECONDS", 0.05)
    assert client.post(f"{_path(customer)}/test").json() == {"ok": False, "error": "timeout"}


def test_a_name_that_cannot_resolve_is_unreachable(setup):
    client, customer, _agent = setup
    _save(client, customer, url=f"https://{'a' * 70}.example.com/hook")
    assert client.post(f"{_path(customer)}/test").json() == {"ok": False, "error": "unreachable"}


def test_a_private_address_is_refused(setup):
    client, customer, _agent = setup
    _save(client, customer, url="http://127.0.0.1:9/hook")
    assert client.post(f"{_path(customer)}/test").json() == {"ok": False, "error": "private"}


def test_the_sample_has_the_shape_of_the_real_one(setup):
    """Receivers are mapped from the sample, so it must not drift."""
    _http, customer, agent = setup

    def shape(value, path=""):
        if isinstance(value, dict) and path not in (".contact.fields", ".timeline[].details", ".actions[].arguments"):
            return {f"{path}.{key}" for key in value} | {name for key, item in value.items() for name in shape(item, f"{path}.{key}")}
        if isinstance(value, list) and value and isinstance(value[0], dict):
            return shape(value[0], f"{path}[]")
        return set()

    conversation_id = _open(customer, agent, acquisition=AD)
    _close(conversation_id)
    with SessionLocal() as db:
        conversation = db.get(Conversation, conversation_id)
        real = conversation_record(db, conversation)
        sample = sample_record(db, db.get(Client, conversation.client_id))
    # The sample shows a number; this conversation has no channel row behind it.
    real["conversation"]["account"] = sample["conversation"]["account"]
    assert shape(real) == shape(sample)
