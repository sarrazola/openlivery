"""Browser sessions renew with use, and each portal of a host keeps its own."""

import uuid
from datetime import datetime, timedelta, timezone

import jwt
import pytest

from app.config import get_settings
from app.models import Client, PortalUser
from app.security import hash_password, renewal_due
from app.sessions import AGENCY_COOKIE, LEGACY_PORTAL_COOKIE, PORTAL_COOKIE
from tests.conftest import TestingSession


def _token(remaining: timedelta, **claims) -> str:
    settings = get_settings()
    return jwt.encode({**claims, "exp": datetime.now(timezone.utc) + remaining}, settings.secret_key, algorithm="HS256")


def _lifetime() -> timedelta:
    return timedelta(minutes=get_settings().access_token_minutes)


def _set_cookies(response) -> dict[str, str]:
    return {c.split("=", 1)[0]: c for c in response.headers.get_list("set-cookie")}


def _expiry(header: str) -> datetime:
    token = header.split("=", 1)[1].split(";", 1)[0]
    payload = jwt.decode(token, get_settings().secret_key, algorithms=["HS256"])
    return datetime.fromtimestamp(payload["exp"], timezone.utc)


def _portal(client, name: str) -> dict:
    created = client.post("/api/clients", json={"name": name})
    assert created.status_code == 201, created.text
    client_id = uuid.UUID(created.json()["id"])
    email = f"ana@{name.lower()}.com"
    with TestingSession() as db:
        row = db.get(Client, client_id)
        row.portal_enabled = True
        user = PortalUser(client_id=client_id, email=email, name="Ana", password_hash=hash_password("test-only-password"))
        db.add(user)
        db.commit()
        return {"slug": row.portal_slug, "client_id": str(client_id), "user_id": str(user.id), "email": email}


def _portal_login(client, portal):
    response = client.post(f"/api/portal/{portal['slug']}/login", json={"email": portal["email"], "password": "test-only-password"})
    assert response.status_code == 200, response.text
    return response


def _portal_claims(portal) -> dict:
    return {"sub": portal["client_id"], "portal_slug": portal["slug"], "type": "portal", "pu": portal["user_id"]}


def test_a_session_ends_after_thirty_idle_days_by_default():
    assert type(get_settings()).model_fields["access_token_minutes"].default == 60 * 24 * 30


@pytest.mark.parametrize(
    ("used", "due"),
    [(timedelta(minutes=5), False), (timedelta(hours=23), False), (timedelta(days=2), True)],
)
def test_renewal_is_due_once_a_day(used, due):
    assert renewal_due(_token(_lifetime() - used, sub="x")) is due


def test_a_short_lifetime_renews_at_half_of_it(monkeypatch):
    monkeypatch.setattr(get_settings(), "access_token_minutes", 60)
    assert renewal_due(_token(timedelta(minutes=50), sub="x")) is False
    assert renewal_due(_token(timedelta(minutes=20), sub="x")) is True


def test_an_invalid_or_expired_token_is_never_renewed():
    assert renewal_due("nonsense") is False
    assert renewal_due(_token(timedelta(minutes=-1), sub="x")) is False


def test_using_the_agency_session_renews_it(authenticated_client):
    client = authenticated_client
    user_id = client.get("/api/auth/me").json()["id"]
    assert AGENCY_COOKIE not in _set_cookies(client.get("/api/auth/me"))  # fresh: left alone

    client.cookies.clear()
    aged = {"cookie": f"{AGENCY_COOKIE}={_token(timedelta(days=1), sub=user_id)}"}
    renewed = _set_cookies(client.get("/api/clients", headers=aged))[AGENCY_COOKIE]
    assert _expiry(renewed) > datetime.now(timezone.utc) + _lifetime() - timedelta(minutes=1)
    assert "HttpOnly" in renewed and "Path=/;" in renewed + ";"


def test_an_expired_or_orphan_agency_session_is_refused_not_renewed(authenticated_client):
    client = authenticated_client
    user_id = client.get("/api/auth/me").json()["id"]
    client.cookies.clear()
    for token in (_token(timedelta(minutes=-1), sub=user_id), _token(timedelta(days=1), sub=str(uuid.uuid4()))):
        response = client.get("/api/auth/me", headers={"cookie": f"{AGENCY_COOKIE}={token}"})
        assert response.status_code == 401
        assert not _set_cookies(response)


def test_using_the_portal_session_renews_it(authenticated_client):
    client = authenticated_client
    portal = _portal(client, "Barberco")
    client.cookies.clear()
    aged = {"cookie": f"{PORTAL_COOKIE}={_token(timedelta(days=1), **_portal_claims(portal))}"}
    response = client.get(f"/api/portal/{portal['slug']}/conversations", headers=aged)
    assert response.status_code == 200, response.text
    renewed = _set_cookies(response)[PORTAL_COOKIE]
    assert _expiry(renewed) > datetime.now(timezone.utc) + _lifetime() - timedelta(minutes=1)
    assert f"Path=/api/portal/{portal['slug']}" in renewed
    # The person behind the session survives the renewal.
    token = renewed.split("=", 1)[1].split(";", 1)[0]
    assert jwt.decode(token, get_settings().secret_key, algorithms=["HS256"])["pu"] == portal["user_id"]


def test_a_removed_member_is_not_renewed(authenticated_client):
    client = authenticated_client
    portal = _portal(client, "Barberco")
    with TestingSession() as db:
        db.get(PortalUser, uuid.UUID(portal["user_id"])).is_active = False
        db.commit()
    client.cookies.clear()
    aged = {"cookie": f"{PORTAL_COOKIE}={_token(timedelta(days=1), **_portal_claims(portal))}"}
    response = client.get(f"/api/portal/{portal['slug']}/me", headers=aged)
    assert response.status_code == 401
    assert not _set_cookies(response)


def test_a_bearer_session_gets_no_cookie(authenticated_client):
    client = authenticated_client
    portal = _portal(client, "Barberco")
    client.cookies.clear()
    aged = {"authorization": f"Bearer {_token(timedelta(days=1), **_portal_claims(portal))}"}
    response = client.get(f"/api/portal/{portal['slug']}/me", headers=aged)
    assert response.status_code == 200
    assert not _set_cookies(response)


def test_two_portals_stay_signed_in_side_by_side(authenticated_client):
    client = authenticated_client
    first, second = _portal(client, "Barberco"), _portal(client, "Bakery")
    _portal_login(client, first)
    _portal_login(client, second)
    for portal in (first, second):
        assert client.get(f"/api/portal/{portal['slug']}/me").json()["portal_slug"] == portal["slug"]

    client.post(f"/api/portal/{first['slug']}/logout")
    assert client.get(f"/api/portal/{first['slug']}/me").status_code == 401
    assert client.get(f"/api/portal/{second['slug']}/me").status_code == 200


def test_a_session_from_before_the_upgrade_carries_over(authenticated_client):
    client = authenticated_client
    portal = _portal(client, "Barberco")
    client.cookies.clear()
    legacy = {"cookie": f"{LEGACY_PORTAL_COOKIE}={_token(timedelta(days=7), **_portal_claims(portal))}"}
    response = client.get(f"/api/portal/{portal['slug']}/me", headers=legacy)
    assert response.status_code == 200
    assert PORTAL_COOKIE in _set_cookies(response)
    # Signing out clears both, so the old cookie cannot sign the person back in.
    cleared = _set_cookies(client.post(f"/api/portal/{portal['slug']}/logout"))
    assert set(cleared) == {PORTAL_COOKIE, LEGACY_PORTAL_COOKIE}
