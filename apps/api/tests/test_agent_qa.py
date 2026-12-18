import uuid

from fastapi.testclient import TestClient


def _agent(client: TestClient, name: str = "Faq") -> str:
    customer = client.post("/api/clients", json={"name": f"{name} Co", "is_active": True}).json()
    client.put("/api/providers/openrouter", json={"api_key": "secret"})
    return client.post(
        "/api/agents",
        json={"client_id": customer["id"], "provider": "openrouter", "model": "gpt-5", "name": name, "instructions": "", "personality": ""},
    ).json()["id"]


def test_a_pair_is_reworded_in_place(authenticated_client: TestClient):
    client = authenticated_client
    agent_id = _agent(client)
    first = client.post(f"/api/agents/{agent_id}/qa", json={"question": "Hours?", "answer": "9 to 5"}).json()
    second = client.post(f"/api/agents/{agent_id}/qa", json={"question": "Shipping?", "answer": "Two days"}).json()

    answer_only = client.patch(f"/api/agents/{agent_id}/qa/{first['id']}", json={"answer": "  9 to 6, Monday to Friday  "})
    assert answer_only.status_code == 200, answer_only.text
    assert answer_only.json() == {"id": first["id"], "question": "Hours?", "answer": "9 to 6, Monday to Friday"}

    both = client.patch(f"/api/agents/{agent_id}/qa/{first['id']}", json={"question": "Opening hours?", "answer": "9 to 6"})
    assert both.json() == {"id": first["id"], "question": "Opening hours?", "answer": "9 to 6"}

    # Editing does not move the pair: it is still the first one.
    listed = client.get(f"/api/agents/{agent_id}/qa").json()
    assert [pair["id"] for pair in listed] == [first["id"], second["id"]]
    assert listed[0]["question"] == "Opening hours?"

    assert "Opening hours?" in client.get(f"/api/agents/{agent_id}/prompt").json()["prompt"]


def test_a_pair_cannot_be_emptied(authenticated_client: TestClient):
    client = authenticated_client
    agent_id = _agent(client)
    pair = client.post(f"/api/agents/{agent_id}/qa", json={"question": "Hours?", "answer": "9 to 5"}).json()
    assert client.patch(f"/api/agents/{agent_id}/qa/{pair['id']}", json={"answer": ""}).status_code == 422
    blank = client.patch(f"/api/agents/{agent_id}/qa/{pair['id']}", json={"question": "   "})
    assert blank.status_code == 422
    assert blank.json()["detail"] == "The question cannot be empty"
    assert client.get(f"/api/agents/{agent_id}/qa").json() == [pair]


def test_a_pair_is_edited_only_through_its_own_agent(authenticated_client: TestClient):
    client = authenticated_client
    agent_id = _agent(client)
    other_id = _agent(client, "Other")
    pair = client.post(f"/api/agents/{agent_id}/qa", json={"question": "Hours?", "answer": "9 to 5"}).json()
    assert client.patch(f"/api/agents/{other_id}/qa/{pair['id']}", json={"answer": "Never"}).status_code == 404
    assert client.patch(f"/api/agents/{agent_id}/qa/{uuid.uuid4()}", json={"answer": "Never"}).status_code == 404
    assert client.get(f"/api/agents/{agent_id}/qa").json() == [pair]
