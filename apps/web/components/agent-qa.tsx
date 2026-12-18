"use client";

import { FormEvent, useMemo, useState } from "react";
import { ChevronDown, MessageSquareText, Pencil, Plus, Search, Trash2 } from "lucide-react";
import { api, messageFrom } from "@/lib/api";
import { useT } from "@/lib/i18n";
import { useToast } from "@/components/toast";
import { PAGE_SIZES, TablePager, pageSlice } from "@/components/table-pager";
import type { QAPair } from "@/types";

// The search and the pager only earn their place once the list is longer than a glance.
const SEARCH_FROM = 6;
const PAGE_SIZE = 10;

/** Lowercase and without accents, so "envio" finds "envío". */
function fold(text: string): string {
  return text.normalize("NFD").replace(/\p{M}/gu, "").toLowerCase();
}

/** An agent's question and answer pairs (agent > Knowledge): a list that stays
 * readable when it is long. Each row shows the question and one line of the
 * answer and opens on click; the list is searched and paged in the browser,
 * since the whole set is already loaded for the prompt preview. */
export function AgentQAPairs({ agentId, pairs, onChange }: { agentId: string; pairs: QAPair[]; onChange: (pairs: QAPair[]) => void }) {
  const t = useT();
  const toast = useToast();
  const [busy, setBusy] = useState(false);
  const [adding, setAdding] = useState(false);
  const [query, setQuery] = useState("");
  const [page, setPage] = useState(0);
  const [pageSize, setPageSize] = useState(PAGE_SIZE);
  const [open, setOpen] = useState<string | null>(null);
  const [editing, setEditing] = useState<QAPair | null>(null);

  const visible = useMemo(() => {
    const needle = fold(query.trim());
    return needle ? pairs.filter((pair) => fold(`${pair.question} ${pair.answer}`).includes(needle)) : pairs;
  }, [pairs, query]);
  const lastPage = Math.max(0, Math.ceil(visible.length / pageSize) - 1);
  const current = Math.min(page, lastPage);
  const formOpen = adding || !pairs.length;

  async function add(event: FormEvent<HTMLFormElement>) {
    event.preventDefault(); setBusy(true);
    const form = event.currentTarget;
    const data = new FormData(form);
    try {
      const pair = await api<QAPair>(`/agents/${agentId}/qa`, { method: "POST", body: JSON.stringify({ question: data.get("question"), answer: data.get("answer") }) });
      const next = [...pairs, pair];
      onChange(next);
      form.reset();
      // A new pair goes last: show it.
      setQuery(""); setPage(Math.max(0, Math.ceil(next.length / pageSize) - 1));
      form.querySelector<HTMLInputElement>("input[name=question]")?.focus();
    } catch (err) { toast.error(messageFrom(err)); } finally { setBusy(false); }
  }

  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!editing) return;
    setBusy(true);
    try {
      const saved = await api<QAPair>(`/agents/${agentId}/qa/${editing.id}`, { method: "PATCH", body: JSON.stringify({ question: editing.question, answer: editing.answer }) });
      onChange(pairs.map((pair) => pair.id === saved.id ? saved : pair));
      setEditing(null);
    } catch (err) { toast.error(messageFrom(err)); } finally { setBusy(false); }
  }

  async function remove(pair: QAPair) {
    try {
      await api(`/agents/${agentId}/qa/${pair.id}`, { method: "DELETE" });
      onChange(pairs.filter((item) => item.id !== pair.id));
    } catch (err) { toast.error(messageFrom(err)); }
  }

  return <section className="panel qa-panel">
    <div className="panel-head">
      <div><h3>{t("agents.detail.qaHeading")}{pairs.length > 0 && <>{" "}<span className="pill qa-count">{pairs.length}</span></>}</h3><p>{t("agents.detail.qaCopy")}</p></div>
      {pairs.length > 0 && !adding && <button type="button" className="button secondary" onClick={() => setAdding(true)}><Plus size={15} /> {t("agents.detail.qaAdd")}</button>}
    </div>
    {formOpen && <form className="qa-form" onSubmit={add}>
      <input name="question" required maxLength={2000} placeholder={t("agents.detail.qaQuestionPlaceholder")} autoFocus={adding} />
      <textarea name="answer" rows={3} required maxLength={8000} placeholder={t("agents.detail.qaAnswerPlaceholder")} />
      <div className="qa-form-actions">
        <button className="button secondary" disabled={busy}><Plus size={15} /> {t("agents.detail.qaAdd")}</button>
        {pairs.length > 0 && <button type="button" className="button ghost" onClick={() => setAdding(false)}>{t("common.cancel")}</button>}
      </div>
    </form>}
    {pairs.length >= SEARCH_FROM && <div className="qa-search"><label className="search-box"><Search size={18} /><input value={query} onChange={(event) => { setQuery(event.target.value); setPage(0); }} placeholder={t("agents.detail.qaSearchPlaceholder")} /></label></div>}
    <div className="qa-list">
      {pageSlice(visible, current, pageSize).map((pair) => editing?.id === pair.id
        ? <form className="qa-item qa-edit" key={pair.id} onSubmit={save}>
            <input value={editing.question} onChange={(event) => setEditing({ ...editing, question: event.target.value })} required maxLength={2000} placeholder={t("agents.detail.qaQuestionPlaceholder")} autoFocus />
            <textarea value={editing.answer} onChange={(event) => setEditing({ ...editing, answer: event.target.value })} rows={4} required maxLength={8000} placeholder={t("agents.detail.qaAnswerPlaceholder")} />
            <div className="qa-form-actions">
              <button className="button secondary" disabled={busy || !editing.question.trim() || !editing.answer.trim()}>{t("common.save")}</button>
              <button type="button" className="button ghost" onClick={() => setEditing(null)}>{t("common.cancel")}</button>
            </div>
          </form>
        : <div className={`qa-item${open === pair.id ? " open" : ""}`} key={pair.id}>
            <button type="button" className="qa-toggle" aria-expanded={open === pair.id} onClick={() => setOpen(open === pair.id ? null : pair.id)}>
              <span className="qa-text"><strong>{pair.question}</strong><small>{pair.answer}</small></span>
              <ChevronDown size={16} className="qa-chevron" />
            </button>
            <button type="button" className="icon-button" onClick={() => setEditing(pair)} disabled={busy} title={t("common.edit")} aria-label={t("common.edit")}><Pencil size={15} /></button>
            <button type="button" className="icon-button danger-icon" onClick={() => remove(pair)} title={t("agents.detail.delete")} aria-label={t("agents.detail.delete")}><Trash2 size={16} /></button>
          </div>)}
      {!pairs.length && <div className="inline-empty slim"><MessageSquareText size={22} /><div><strong>{t("agents.detail.qaEmpty")}</strong></div></div>}
      {pairs.length > 0 && !visible.length && <div className="inline-empty slim"><Search size={22} /><div><strong>{t("agents.detail.qaNoMatch")}</strong></div></div>}
    </div>
    {visible.length > PAGE_SIZES[0] && <TablePager label={t("agents.detail.qaCount", { count: visible.length })} total={visible.length} page={current} pageSize={pageSize} onPage={setPage} onPageSize={(size) => { setPageSize(size); setPage(0); }} />}
  </section>;
}
