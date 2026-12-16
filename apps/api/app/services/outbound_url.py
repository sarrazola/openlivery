"""Addresses a person typed and the server then calls: an agent's HTTP tools
and a client's conversation webhook."""

import ipaddress
import socket
from urllib.parse import urlparse

from ..config import get_settings


def refusal(url: str) -> str | None:
    """Why ``url`` must not be called: ``invalid``, ``unresolved`` or
    ``private``. None when it can be. Private covers loopback and reserved
    addresses too (SSRF).

    Callers do not follow redirects. DNS rebinding between this check and the
    request remains theoretically possible; pinning the resolved IP is not
    worth the transport complexity here. Resolves the host, so call it off the
    event loop when the caller is on it.
    """
    if get_settings().tools_allow_private_urls:
        return None
    host = urlparse(url).hostname
    if not host:
        return "invalid"
    try:
        infos = socket.getaddrinfo(host, None)
    except (OSError, UnicodeError):  # UnicodeError: not a name DNS can hold
        return "unresolved"
    for info in infos:
        address = ipaddress.ip_address(info[4][0])
        if address.is_private or address.is_loopback or address.is_link_local or address.is_reserved:
            return "private"
    return None
