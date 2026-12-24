from fastapi import APIRouter, Depends, HTTPException, Response, status
from sqlalchemy import select, text
from sqlalchemy.orm import Session

from ..database import get_db
from ..deps import get_current_user
from ..models import Agency, User
from ..ratelimit import login_rate_limit
from ..schemas import LoginRequest, RegisterRequest, UserOut
from ..security import hash_password, verify_password
from ..sessions import end_agency_session, start_agency_session
from ..slugs import unique_slug


router = APIRouter(prefix="/auth", tags=["Authentication"])


def _registration_open(db: Session) -> bool:
    return db.scalar(select(Agency.id).limit(1)) is None


@router.get("/status", dependencies=[Depends(login_rate_limit)])
def auth_status(db: Session = Depends(get_db)):
    # Public: lets the login page decide between first-run setup (no agency
    # yet) and sign-in only (single-agency instance already configured).
    has_agency = db.scalar(select(Agency.id).limit(1)) is not None
    return {
        "needs_setup": not has_agency,
        "registration_open": not has_agency,
    }


@router.post(
    "/register",
    response_model=UserOut,
    status_code=status.HTTP_201_CREATED,
    dependencies=[Depends(login_rate_limit)],
)
def register(payload: RegisterRequest, response: Response, db: Session = Depends(get_db)):
    # There is no owner row to lock on first run. Serialize setup attempts on
    # the table, then check again after any earlier attempt commits or rolls
    # back. Ordinary reads remain available and the lock ends with the transaction.
    db.execute(text("LOCK TABLE agencies IN EXCLUSIVE MODE"))
    if not _registration_open(db):
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail="Registration is closed on this instance",
        )
    email = payload.email.lower()
    if db.scalar(select(User).where(User.email == email)):
        raise HTTPException(status_code=409, detail="A user with that email already exists")
    agency_name = payload.agency_name.strip()
    agency = Agency(name=agency_name, slug=unique_slug(db, Agency, "slug", agency_name))
    user = User(
        agency=agency,
        name=payload.name.strip(),
        email=email,
        password_hash=hash_password(payload.password),
    )
    db.add(user)
    db.commit()
    db.refresh(user)
    start_agency_session(response, str(user.id))
    return user


@router.post("/login", response_model=UserOut, dependencies=[Depends(login_rate_limit)])
def login(payload: LoginRequest, response: Response, db: Session = Depends(get_db)):
    user = db.scalar(select(User).where(User.email == payload.email.lower()))
    if not user or not verify_password(payload.password, user.password_hash):
        raise HTTPException(status_code=401, detail="Incorrect email or password")
    start_agency_session(response, str(user.id))
    return user


@router.post("/logout", status_code=status.HTTP_204_NO_CONTENT)
def logout(response: Response):
    end_agency_session(response)


@router.get("/me", response_model=UserOut)
def me(user: User = Depends(get_current_user)):
    return user
