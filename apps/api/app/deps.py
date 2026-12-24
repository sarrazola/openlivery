import uuid

from fastapi import Cookie, Depends, HTTPException, Response, status
from sqlalchemy.orm import Session

from .database import get_db
from .models import User
from .security import decode_access_token, renewal_due
from .sessions import start_agency_session


def get_current_user(
    access_token: str | None = Cookie(default=None),
    db: Session = Depends(get_db),
    response: Response = None,  # type: ignore[assignment]  # injected; absent when called directly
) -> User:
    if not access_token:
        raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="You are not signed in")
    user_id = decode_access_token(access_token)
    if not user_id:
        raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="The session expired")
    try:
        parsed_id = uuid.UUID(user_id)
    except ValueError as exc:
        raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Invalid session") from exc
    user = db.get(User, parsed_id)
    if not user:
        raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="User not found")
    if response is not None and renewal_due(access_token):
        start_agency_session(response, str(user.id))
    return user
