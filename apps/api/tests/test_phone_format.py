"""The number WhatsApp reports is not always the one other systems accept."""

import uuid

import pytest
from fastapi.testclient import TestClient

from app.database import SessionLocal
from app.services.contacts import find_contact, resolve_contact
from app.services.phone_format import e164, other_form


@pytest.mark.parametrize("stored, sent", [
    ("573001234567", "+573001234567"),
    ("34612345678", "+34612345678"),
    ("5491123456789", "+5491123456789"),
    ("5217206934595", "+527206934595"),   # Mexico as WhatsApp writes it
    ("527206934595", "+527206934595"),
    ("551187654321", "+5511987654321"),   # a Brazilian account from before the ninth digit
    ("5511987654321", "+5511987654321"),
    ("551133334444", "+551133334444"),    # a Brazilian landline takes no ninth digit
])
def test_numbers_leave_in_international_form(stored, sent):
    assert e164(stored) == sent


def test_a_line_shown_with_spaces_is_sent_the_same_way():
    from app.services.conversation_record import _line_phone

    assert _line_phone("+57 300 123 4567") == "+573001234567"
    assert _line_phone("Front desk") == "Front desk" and _line_phone(None) is None


def test_a_number_without_its_country_is_not_guessed():
    assert e164("3001234567") is None and e164("123") is None


def test_the_two_forms_point_at_each_other():
    for one, two in (("5217206934595", "527206934595"), ("551187654321", "5511987654321")):
        assert (other_form(one), other_form(two)) == (two, one)
    assert other_form("573001234567") is None and other_form("551133334444") is None


def test_either_form_finds_the_same_contact(authenticated_client: TestClient):
    """A system that got the number in its international form calls back with it."""
    client_id = uuid.UUID(authenticated_client.post("/api/clients", json={"name": "Dental", "is_active": True}).json()["id"])
    with SessionLocal() as db:
        contact = resolve_contact(db, client_id, phone="5217206934595", name="Ana")
        db.commit()
        assert resolve_contact(db, client_id, phone="527206934595").id == contact.id
        db.commit()
        assert contact.phone == "5217206934595"
        # With both on file, the exact one wins.
        assert find_contact(db, client_id, "5217206934595").id == contact.id
        assert find_contact(db, client_id, "527206934596") is None
