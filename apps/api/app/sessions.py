"""The browser session cookies: how they are set, renewed and cleared.

A session lasts ``access_token_minutes`` from its last use, not from sign-in.
Tokens are stateless, so using one near the end of its life would otherwise
sign out somebody in the middle of their work; instead, a request carrying a
token that is no longer fresh gets a new one on its response.

Only cookies are renewed. A native client holds its token itself, and a cookie
on its responses would shadow the bearer credential it sends.
"""

from fastapi import Response

from .config import get_settings
from .security import create_access_token, create_portal_token


AGENCY_COOKIE = "access_token"
PORTAL_COOKIE = "portal_session"
# One cookie for every portal of the host, so signing in to one ended the
# session in another. Still read, so nobody is signed out by an upgrade; a
# request that carries it gets the portal's own cookie when it is renewed.
LEGACY_PORTAL_COOKIE = "portal_access_token"


def _portal_path(slug: str) -> str:
    # Scoped to the portal's own API, which is what keeps two portals on one
    # host apart and one portal's cookie off every other request.
    return f"/api/portal/{slug}"


def _set(response: Response, key: str, value: str, path: str) -> None:
    settings = get_settings()
    response.set_cookie(
        key=key,
        value=value,
        httponly=True,
        secure=settings.cookie_secure,
        samesite=settings.cookie_samesite,
        max_age=settings.access_token_minutes * 60,
        path=path,
    )


def start_agency_session(response: Response, user_id: str) -> None:
    _set(response, AGENCY_COOKIE, create_access_token(user_id), "/")


def end_agency_session(response: Response) -> None:
    response.delete_cookie(AGENCY_COOKIE, path="/")


def start_portal_session(response: Response, client_id: str, slug: str, portal_user_id: str | None) -> None:
    _set(response, PORTAL_COOKIE, create_portal_token(client_id, slug, portal_user_id), _portal_path(slug))


def end_portal_session(response: Response, slug: str) -> None:
    response.delete_cookie(PORTAL_COOKIE, path=_portal_path(slug))
    response.delete_cookie(LEGACY_PORTAL_COOKIE, path="/")
