"""Conversation webhooks.

The address a client's conversations are posted to when they are resolved, and
the queue of the ones still to send. Two new tables; nothing existing changes."""
from alembic import op
import sqlalchemy as sa

revision = "0063_conversation_webhooks"
down_revision = "0062_contact_whatsapp_blocks"
branch_labels = None
depends_on = None


def upgrade():
    op.create_table(
        "conversation_webhooks",
        sa.Column("id", sa.Uuid(), primary_key=True),
        sa.Column("client_id", sa.Uuid(), sa.ForeignKey("clients.id", ondelete="CASCADE"), nullable=False),
        sa.Column("url", sa.Text(), nullable=False),
        sa.Column("encrypted_headers", sa.Text(), nullable=True),
        sa.Column("is_enabled", sa.Boolean(), nullable=False, server_default="true"),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False),
        sa.UniqueConstraint("client_id", name="uq_conversation_webhooks_client_id"),
    )
    op.create_table(
        "conversation_webhook_deliveries",
        sa.Column("id", sa.Uuid(), primary_key=True),
        sa.Column("webhook_id", sa.Uuid(), sa.ForeignKey("conversation_webhooks.id", ondelete="CASCADE"), nullable=False),
        sa.Column("conversation_id", sa.Uuid(), nullable=False),
        sa.Column("status", sa.String(20), nullable=False, server_default="pending"),
        sa.Column("attempts", sa.Integer(), nullable=False, server_default="0"),
        sa.Column("next_attempt_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("claimed_until", sa.DateTime(timezone=True), nullable=True),
        sa.Column("last_attempt_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("error", sa.String(40), nullable=True),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
    )
    op.create_index("ix_conversation_webhook_deliveries_webhook_id", "conversation_webhook_deliveries", ["webhook_id"])
    op.create_index("ix_conversation_webhook_deliveries_next_attempt_at", "conversation_webhook_deliveries", ["next_attempt_at"])


def downgrade():
    op.drop_table("conversation_webhook_deliveries")
    op.drop_table("conversation_webhooks")
