"""Conversation lifecycle: status changes, reply timing and the activity
events that narrate them inside the thread.

``mode`` (who answers) and ``status`` (where the case stands) are kept apart
on purpose: resolving does not hand the conversation back to the AI, and
taking control does not reopen a resolved case. What links them is the
activity trail, so a person reading the thread sees both.
"""

from __future__ import annotations

from datetime import datetime, timedelta

from sqlalchemy import func, select
from sqlalchemy.orm import Session

from ..models import Conversation, Message, PortalUser, now_utc
from .conversation_webhooks import queue_resolved


STATUSES = ("open", "resolved")

RESOLVED_IS_FINAL = "A resolved conversation stays resolved. The contact's next message opens a new one."


class ConversationClosed(ValueError):
    """Raised when something tries to act on a resolved conversation."""


def ensure_open(conversation: Conversation) -> None:
    if conversation.status == "resolved":
        raise ConversationClosed(RESOLVED_IS_FINAL)

# English fallbacks for clients that do not translate events themselves.
_ACTIVITY_TEXT = {
    "answered_from_phone": "{actor} replied from the phone; the AI is temporarily paused",
    "resumed_after_phone": "The phone pause ended; the AI can reply again",
    "routed_by_tag": "Routed to {target}: the contact is tagged {tag}",
    "resolved": "{actor} resolved the conversation",
    "reopened": "{actor} reopened the conversation",
    "reopened_by_contact": "Reopened: the contact wrote again",
    "taken_over": "{actor} took over the conversation",
    "returned_to_ai": "{actor} returned the conversation to the AI",
    "auto_resolved": "Resolved automatically after {hours} h without activity",
    "resolved_by_agent": "{actor} resolved the conversation: {reason}",
    "closed_unanswered": "Resolved after {hours} h without an answer to the follow-ups",
    "ended_by_contact": "{actor} ended the chat",
    "closing_task_done": "{actor} ran the closing task: {tools}",
    "closing_task_skipped": "{actor} checked the closing task and had nothing to do",
    "closing_task_failed": "{actor} could not complete the closing task",
    "self_assigned": "{actor} is now handling the conversation",
    "assigned": "{actor} assigned the conversation to {assignee}",
    "transferred": "{actor} transferred the conversation to {assignee}",
    "unassigned": "{actor} released the conversation",
    "started": "{actor} started the conversation",
    "team_assigned": "{actor} moved the conversation to {team}",
    "team_removed": "{actor} took the conversation out of {team}",
    "escalated": "{actor} escalated the conversation to {target}: {reason}",
    "archived": "{actor} archived the conversation",
    "unarchived": "{actor} restored the conversation from the archive",
    "blocked": "{actor} blocked the contact",
    "unblocked": "{actor} unblocked the contact; messages sent while blocked were not answered",
}


def record_activity(
    db: Session, conversation: Conversation, event: str, *, actor: str | None = None, details: dict | None = None
) -> Message:
    """Append an activity event to the thread. Never sent out, never fed to the model."""
    text = _ACTIVITY_TEXT[event].format(actor=actor or "Someone", **(details or {}))
    message = Message(
        conversation_id=conversation.id,
        role="system",
        kind="activity",
        activity={"event": event, **(details or {})},
        content=text,
        sender_type="system",
        sender_name=actor,
    )
    db.add(message)
    conversation.updated_at = now_utc()
    return message


def set_status(db: Session, conversation: Conversation, status: str, *, actor: str | None = None) -> bool:
    """Move the conversation to ``status`` if it is not there already.

    Returns whether anything changed, so callers can skip a commit and avoid
    a duplicate activity line when a button is pressed twice.
    """
    if status not in STATUSES:
        raise ValueError(f"Unknown conversation status: {status}")
    if conversation.status == status:
        return False
    if status == "open":
        # Cases end; they do not come back. The next message from the
        # contact opens a fresh conversation for the same person.
        ensure_open(conversation)
    now = now_utc()
    conversation.status = status
    conversation.status_changed_at = now
    if status == "resolved":
        from .phone_handover import cancel_phone_pause
        cancel_phone_pause(conversation)
        cancel_follow_up(conversation)
        conversation.resolved_at = now
        conversation.waiting_since = None
        record_activity(db, conversation, "resolved", actor=actor)
        queue_resolved(db, conversation)
    else:
        conversation.resolved_at = None
        record_activity(db, conversation, "reopened", actor=actor)
    return True


def set_archived(db: Session, conversation: Conversation, archived: bool, *, actor: str | None = None) -> bool:
    """Move the conversation in or out of the archive.

    Archiving closes the case first when it is still open: an archived
    conversation is history, nobody answers it. Restoring brings it back as
    resolved, not open; the contact's next message opens a new one anyway.
    """
    if bool(conversation.archived_at) == archived:
        return False
    if archived:
        set_status(db, conversation, "resolved", actor=actor)
        conversation.archived_at = now_utc()
        record_activity(db, conversation, "archived", actor=actor)
    else:
        conversation.archived_at = None
        record_activity(db, conversation, "unarchived", actor=actor)
    return True


def set_mode(
    db: Session, conversation: Conversation, mode: str, *, actor: str | None = None, user: PortalUser | None = None
) -> bool:
    """Switch who answers, and leave a trace of it in the thread.

    Taking over from the portal also hands the conversation to that person;
    giving it back to the AI releases it, since nobody is handling it now.
    """
    from .phone_handover import cancel_phone_pause
    timed = conversation.phone_pause_until is not None
    if conversation.mode == mode and not timed:
        return False
    ensure_open(conversation)
    cancel_phone_pause(conversation)
    cancel_follow_up(conversation)
    conversation.mode = mode
    now = now_utc()
    if mode == "human":
        conversation.taken_over_at = now
        if user:
            conversation.assignee_id = user.id
            conversation.assigned_at = now
    else:
        conversation.assignee_id = None
        conversation.assigned_at = None
    record_activity(db, conversation, "taken_over" if mode == "human" else "returned_to_ai", actor=actor)
    return True


def assign(
    db: Session,
    conversation: Conversation,
    assignee: PortalUser | None,
    *,
    actor: str | None = None,
    actor_user: PortalUser | None = None,
) -> bool:
    """Hand the conversation to ``assignee`` (None releases it).

    Assigning a person means a person answers, so the AI steps aside. The
    thread says what happened in the words people use: took it, assigned
    it, transferred it, released it.
    """
    from .phone_handover import cancel_phone_pause
    timed = conversation.phone_pause_until is not None and assignee is not None
    if timed:
        cancel_phone_pause(conversation)
    new_id = assignee.id if assignee else None
    if not timed and conversation.assignee_id == new_id and (assignee is None or conversation.mode == "human"):
        return False
    ensure_open(conversation)
    previous = conversation.assignee
    now = now_utc()
    conversation.assignee_id = new_id
    conversation.assigned_at = now if assignee else None
    if assignee and conversation.mode != "human":
        conversation.mode = "human"
        conversation.taken_over_at = now
    if assignee:
        cancel_follow_up(conversation)
    if assignee is None:
        event, details = "unassigned", None
    elif actor_user and assignee.id == actor_user.id:
        event, details = "self_assigned", {"assignee": assignee.name}
    elif previous and previous.id != assignee.id:
        event, details = "transferred", {"assignee": assignee.name, "from": previous.name}
    else:
        event, details = "assigned", {"assignee": assignee.name}
    record_activity(db, conversation, event, actor=actor, details=details)
    return True


def set_team(
    db: Session,
    conversation: Conversation,
    team,
    *,
    actor: str | None = None,
) -> bool:
    """Move the conversation into ``team`` (None takes it out of its tray).

    Moving trays does not by itself touch mode or assignee; the routing
    service decides who picks it up. It does drop an assignee who is not a
    member of the new team, the way a physical tray would.
    """
    new_id = team.id if team else None
    if conversation.team_id == new_id:
        return False
    ensure_open(conversation)
    previous = conversation.team
    # Assign the relationship, not the id: callers keep reading
    # ``conversation.team`` in the same transaction (routing does).
    conversation.team = team
    if team is None:
        record_activity(
            db, conversation, "team_removed", actor=actor, details={"team": previous.name if previous else ""}
        )
        return True
    if conversation.assignee_id and conversation.assignee_id not in {
        member.portal_user_id for member in team.members
    }:
        conversation.assignee_id = None
        conversation.assigned_at = None
    record_activity(db, conversation, "team_assigned", actor=actor, details={"team": team.name})
    return True


def note_inbound(db: Session, conversation: Conversation) -> None:
    """A contact wrote: they are waiting, and a resolved case is open again."""
    now = now_utc()
    cancel_follow_up(conversation)
    if conversation.waiting_since is None:
        conversation.waiting_since = now
    if conversation.status == "resolved":
        conversation.status = "open"
        conversation.status_changed_at = now
        conversation.resolved_at = None
        record_activity(db, conversation, "reopened_by_contact")


def note_reply(conversation: Conversation) -> None:
    """Something answered the contact, whether the AI or a person."""
    now = now_utc()
    if conversation.first_reply_at is None:
        conversation.first_reply_at = now
    conversation.waiting_since = None


def cancel_follow_up(conversation: Conversation) -> bool:
    """Stop the inactivity follow-up clock. Whatever makes the contact's
    silence stop mattering calls this: they wrote, a person took the
    conversation, or the case ended."""
    changed = conversation.follow_up_due_at is not None
    conversation.pending_resolution = None
    conversation.follow_up_anchor_at = None
    conversation.follow_up_due_at = None
    conversation.follow_up_step = 0
    conversation.follow_up_claimed_until = None
    return changed


def resolve_without_a_person(
    db: Session, conversation: Conversation, event: str, *, actor: str | None = None, details: dict | None = None
) -> bool:
    """Close a case nobody pressed Resolve on: it went idle, the follow-ups
    went unanswered, or the agent settled it. The activity line says which,
    so the thread and the reports can tell these endings from a person's."""
    if conversation.status == "resolved":
        return False
    from .phone_handover import cancel_phone_pause
    cancel_phone_pause(conversation)
    cancel_follow_up(conversation)
    stamp = now_utc()
    conversation.status = "resolved"
    conversation.status_changed_at = stamp
    conversation.resolved_at = stamp
    conversation.waiting_since = None
    record_activity(db, conversation, event, actor=actor, details=details)
    queue_resolved(db, conversation)
    return True


def hours_shown(minutes: float) -> float | int:
    """A duration as the activity lines print it: whole hours without a decimal."""
    hours = round(minutes / 60, 1)
    return int(hours) if float(hours).is_integer() else hours


def resolve_idle_ai_conversations(db: Session, *, hours: float, now: datetime | None = None) -> int:
    """Resolve open AI-handled conversations idle for ``hours``.

    Idle means no exchanged message from either side, so a case the AI
    answered and the contact never followed up on leaves the open list on
    its own. Human-held conversations are left alone on purpose: the person
    who took them over is the only one who closes them.
    """
    if hours <= 0:
        return 0
    cutoff = (now or now_utc()) - timedelta(hours=hours)
    last_message_at = (
        select(func.max(Message.created_at))
        .where(Message.conversation_id == Conversation.id, Message.kind == "message")
        .correlate(Conversation)
        .scalar_subquery()
    )
    idle = db.scalars(
        select(Conversation).where(
            Conversation.status == "open",
            Conversation.mode == "ai",
            func.coalesce(last_message_at, Conversation.created_at) < cutoff,
        )
    ).all()
    shown = int(hours) if float(hours).is_integer() else hours
    for conversation in idle:
        resolve_without_a_person(db, conversation, "auto_resolved", details={"hours": shown})
    if idle:
        db.commit()
    return len(idle)


def exchanged_only(query):
    """Restrict a Message query to what was exchanged with the contact."""
    return query.where(Message.kind == "message")
