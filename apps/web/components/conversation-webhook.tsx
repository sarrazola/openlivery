"use client";

import { FormEvent, useCallback, useEffect, useState } from "react";
import { ChevronDown, ChevronRight, KeyRound, LoaderCircle, Pencil, Plus, Power, Send, Trash2 } from "lucide-react";
import { HeadersEditor, headersToDict, type HeaderRow } from "@/components/agent-tools/headers-editor";
import { Alert, Modal } from "@/components/ui";
import { ConfirmModal } from "@/components/confirm-modal";
import { CopyButton } from "@/components/copy-button";
import { useToast } from "@/components/toast";
import { api, messageFrom } from "@/lib/api";
import { formatWhen } from "@/lib/datetime";
import { useLanguage, useT } from "@/lib/i18n";
import type { ConversationWebhook } from "@/types";

/** Where the data of each conversation goes once it is resolved: one address of
 * another system, what it asks for to let us in, how the last delivery went
 * and the document it receives. `base` is the client's URL. */
export function ConversationWebhookView({ base }: { base: string }) {
  const t = useT();
  const { lang } = useLanguage();
  const toast = useToast();
  const path = `${base}/conversation-webhook`;
  const [webhook, setWebhook] = useState<ConversationWebhook | null>(null);
  const [loaded, setLoaded] = useState(false);
  const [sample, setSample] = useState("");
  const [open, setOpen] = useState(false);
  const [editing, setEditing] = useState(false);
  const [deleting, setDeleting] = useState(false);
  const [testing, setTesting] = useState(false);
  const [error, setError] = useState("");

  const load = useCallback(async () => {
    try { setWebhook(await api<ConversationWebhook | null>(path)); setLoaded(true); }
    catch (err) { setError(messageFrom(err)); }
  }, [path]);
  useEffect(() => { load(); }, [load]);
  useEffect(() => {
    if (!open || sample) return;
    api<Record<string, unknown>>(`${path}/sample`).then((body) => setSample(JSON.stringify(body, null, 2))).catch((err) => setError(messageFrom(err)));
  }, [open, sample, path]);

  function problem(code: string): string {
    if (code === "http_401" || code === "http_403") return t("clients.conversationWebhook.errorAuth", { status: code.slice(5) });
    if (code.startsWith("http_")) return t("clients.conversationWebhook.errorHttp", { status: code.slice(5) });
    if (code === "timeout") return t("clients.conversationWebhook.errorTimeout");
    if (code === "private") return t("clients.conversationWebhook.errorPrivate");
    if (code === "unreadable") return t("clients.conversationWebhook.errorUnreadable");
    return t("clients.conversationWebhook.errorUnreachable");
  }

  async function toggle(current: ConversationWebhook) {
    try { setWebhook(await api<ConversationWebhook>(path, { method: "PUT", body: JSON.stringify({ url: current.url, is_enabled: !current.is_enabled }) })); }
    catch (err) { setError(messageFrom(err)); }
  }

  async function test() {
    setTesting(true); setError("");
    try {
      const result = await api<{ ok: boolean; error: string | null }>(`${path}/test`, { method: "POST" });
      if (result.ok) toast.success(t("clients.conversationWebhook.testOk"));
      else toast.error(t("clients.conversationWebhook.testFailed", { problem: problem(result.error ?? "") }));
    } catch (err) { setError(messageFrom(err)); } finally { setTesting(false); }
  }

  async function remove() {
    await api(path, { method: "DELETE" });
    setWebhook(null); setDeleting(false); setOpen(false);
  }

  function lastDelivery(current: ConversationWebhook): string {
    const last = current.last_delivery;
    if (!last) return t("clients.conversationWebhook.never");
    if (last.status === "delivered") return t("clients.conversationWebhook.delivered", { when: formatWhen(last.at, lang) });
    const what = problem(last.error ?? "");
    return last.next_attempt_at
      ? t("clients.conversationWebhook.retrying", { problem: what, when: formatWhen(last.next_attempt_at, lang) })
      : t("clients.conversationWebhook.failed", { problem: what, when: formatWhen(last.at, lang) });
  }
  const failing = Boolean(webhook?.is_enabled && webhook.last_delivery?.error);

  return <section className="form-section">
    <div className="section-copy"><h2>{t("clients.conversationWebhook.title")}</h2><p>{t("clients.conversationWebhook.intro")}</p></div>
    <div className="form-fields contact-fields">
      {webhook && <div className="contact-field-row webhook-row">
        <div className="contact-field-main">
          <button type="button" className="webhook-toggle" onClick={() => setOpen(!open)} aria-expanded={open} title={open ? t("clients.conversationWebhook.hideDetails") : t("clients.conversationWebhook.showDetails")}>
            {open ? <ChevronDown size={16} /> : <ChevronRight size={16} />}
            <span className="contact-field-text">
              <strong><span className="webhook-address">{webhook.url}</span> {!webhook.is_enabled ? <span className="pill">{t("clients.webhooks.off")}</span> : failing && <span className="pill red">{t("clients.conversationWebhook.failing")}</span>}</strong>
              <small>{lastDelivery(webhook)}{webhook.has_headers && ` · ${t("clients.conversationWebhook.withAuth")}`}</small>
            </span>
          </button>
          <span className="escalation-actions">
            <button type="button" className="icon-button" onClick={() => toggle(webhook)} title={webhook.is_enabled ? t("clients.webhooks.turnOff") : t("clients.webhooks.turnOn")} aria-label={webhook.is_enabled ? t("clients.webhooks.turnOff") : t("clients.webhooks.turnOn")}><Power size={15} /></button>
            <button type="button" className="icon-button" onClick={() => setEditing(true)} title={t("clients.webhooks.edit")} aria-label={t("clients.webhooks.edit")}><Pencil size={15} /></button>
            <button type="button" className="icon-button danger" onClick={() => setDeleting(true)} title={t("clients.webhooks.deleteAction")} aria-label={t("clients.webhooks.deleteAction")}><Trash2 size={15} /></button>
          </span>
        </div>
        {open && <>
          {sample && <div className="webhook-detail">{t("clients.conversationWebhook.exampleLabel")}<div className="url-preview webhook-example webhook-document"><pre>{sample}</pre><CopyButton text={sample} /></div><span className="field-help">{t("clients.conversationWebhook.exampleHelp")}</span></div>}
        </>}
      </div>}
      {loaded && !webhook && <p className="esc-empty">{t("clients.conversationWebhook.empty")}</p>}
      {loaded && <div>{webhook
        ? <button type="button" className="button secondary small" onClick={test} disabled={testing}>{testing ? <LoaderCircle className="spin" size={14} /> : <Send size={14} />} {t("clients.conversationWebhook.test")}</button>
        : <button type="button" className="button secondary small" onClick={() => setEditing(true)}><Plus size={14} /> {t("clients.conversationWebhook.add")}</button>}</div>}
      {error && <Alert>{error}</Alert>}
    </div>
    {editing && <AddressModal path={path} webhook={webhook} onClose={() => setEditing(false)} onSaved={(saved) => { setWebhook(saved); setEditing(false); }} />}
    {deleting && <ConfirmModal
      title={t("clients.conversationWebhook.deleteTitle")}
      message={t("clients.conversationWebhook.deleteMessage")}
      confirmLabel={t("clients.webhooks.deleteAction")}
      cancelLabel={t("common.cancel")}
      confirmIcon={<Trash2 size={15} />}
      onConfirm={remove}
      onClose={() => setDeleting(false)}
    />}
  </section>;
}

function AddressModal({ path, webhook, onClose, onSaved }: { path: string; webhook: ConversationWebhook | null; onClose: () => void; onSaved: (saved: ConversationWebhook) => void }) {
  const t = useT();
  const [url, setUrl] = useState(webhook?.url ?? "");
  // Null until the person opens it: what is stored is never shown, only replaced.
  const [auth, setAuth] = useState<HeaderRow[] | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setBusy(true); setError("");
    // Opened and left blank keeps what is stored; only deleting every row removes it.
    const filled = auth?.filter((row) => row.value.trim()) ?? [];
    const headers = filled.length || auth?.length === 0 ? headersToDict(filled) : undefined;
    try { onSaved(await api<ConversationWebhook>(path, { method: "PUT", body: JSON.stringify({ url: url.trim(), is_enabled: webhook?.is_enabled ?? true, headers }) })); }
    catch (err) { setError(messageFrom(err)); } finally { setBusy(false); }
  }

  return <Modal open title={webhook ? t("clients.conversationWebhook.editTitle") : t("clients.conversationWebhook.addTitle")} description={t("clients.conversationWebhook.modalCopy")} onClose={onClose}>
    <form className="modal-form" onSubmit={submit}>
      <label>{t("clients.conversationWebhook.urlLabel")}<input type="url" value={url} maxLength={2048} onChange={(e) => setUrl(e.target.value)} placeholder="https://" autoFocus required />
        <span className="field-help">{t("clients.conversationWebhook.urlHelp")}</span>
      </label>
      {auth
        ? <div className="webhook-auth"><span className="field-label">{t("clients.conversationWebhook.authLabel")}</span><HeadersEditor rows={auth} onChange={setAuth} /><span className="field-help">{t("clients.conversationWebhook.authHelp")}</span></div>
        : <div className="webhook-auth-closed">{webhook?.has_headers && <span className="field-help">{t("clients.conversationWebhook.authStored")}</span>}<button type="button" className="button ghost small" onClick={() => setAuth([{ key: "Authorization", value: "" }])}><KeyRound size={14} /> {webhook?.has_headers ? t("clients.conversationWebhook.authChange") : t("clients.conversationWebhook.authAdd")}</button></div>}
      {error && <Alert>{error}</Alert>}
      <div className="modal-actions">
        <button type="button" className="button" onClick={onClose}>{t("common.cancel")}</button>
        <button className="button primary" disabled={busy || !url.trim()}>{busy ? <LoaderCircle className="spin" size={16} /> : webhook ? t("clients.webhooks.saveChanges") : t("clients.conversationWebhook.add")}</button>
      </div>
    </form>
  </Modal>;
}
