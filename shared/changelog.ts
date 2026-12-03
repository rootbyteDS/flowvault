/**
 * Versionsnachrichten im Git-Stil und Changelog – geteilt zwischen Core, MCP-Dienst und Oberfläche.
 *
 * Eine Versionsnachricht beschreibt das Warum einer Änderung. Die erste Zeile ist der Titel (in Listen
 * angezeigt), ab der dritten Zeile folgt der Text. Das Was liefert FlowVault selbst (ChangeSummary, KI-Text).
 */
import type { ChangeSummary } from './diff.ts';

/** Höchstlänge einer Versionsnachricht in Zeichen. */
export const MESSAGE_MAX = 10_000;
/** Empfohlene Höchstlänge der ersten Zeile; Listen kürzen darüber hinaus. */
export const MESSAGE_TITLE_MAX = 120;
/** Trennlinie, unter der ein Agent seinen Text an eine vorhandene Nachricht anhängt. */
export const MESSAGE_SEPARATOR = '\n\n---\n\n';

/** Wer die Nachricht geschrieben hat: `manual` (Oberfläche) oder `agent:<Tokenname>`. */
export type MessageSource = 'manual' | `agent:${string}`;

/** Zeilenenden vereinheitlichen, Leerraum am Rand entfernen, auf MESSAGE_MAX kürzen. */
export function normalizeMessage(text: unknown): string {
  const s = String(text ?? '').replace(/\r\n?/g, '\n').trim();
  return s.length > MESSAGE_MAX ? s.slice(0, MESSAGE_MAX).trimEnd() : s;
}

/** Erste nicht leere Zeile – der Titel. */
export function messageTitle(text: string | null | undefined): string {
  if (!text) return '';
  return text.split('\n').find((l) => l.trim())?.trim() ?? '';
}

/** Alles nach der ersten nicht leeren Zeile – der Text. */
export function messageBody(text: string | null | undefined): string {
  if (!text) return '';
  const lines = text.split('\n');
  const first = lines.findIndex((l) => l.trim());
  return first < 0 ? '' : lines.slice(first + 1).join('\n').trim();
}

export function agentSource(tokenName: string): MessageSource {
  return `agent:${tokenName.replace(/\s+/g, ' ').trim().slice(0, 60)}`;
}

/**
 * Nachricht eines Agents an eine Version schreiben, ohne Vorhandenes zu verlieren:
 * - keine Nachricht vorhanden → die neue,
 * - genau derselbe Text schon vorhanden → unverändert,
 * - sonst → neue Nachricht unter einer Trennlinie angehängt.
 * Die erste Zeile (Titel) bleibt damit immer die zuerst geschriebene.
 */
export function mergeAgentMessage(existing: string | null | undefined, incoming: string): string {
  const next = normalizeMessage(incoming);
  const prev = (existing ?? '').trim();
  if (!prev) return next;
  if (!next || prev === next || prev.split(MESSAGE_SEPARATOR.trim()).some((part) => part.trim() === next)) return prev;
  return normalizeMessage(`${prev}${MESSAGE_SEPARATOR}${next}`);
}

// ───────────── Kunden ─────────────

export interface Customer {
  id: number;
  name: string;
  /** Kleinbuchstaben, Ziffern, Bindestrich */
  slug: string;
  /** n8n-Tag, an dem die Workflows des Kunden erkannt werden */
  tag: string;
  /** Instanzen, auf denen der Kunde Workflows hat; null = alle */
  instances: number[] | null;
  createdAt: number;
}

export const SLUG_RE = /^[a-z0-9](?:[a-z0-9-]{0,62}[a-z0-9])?$/;

export function slugify(name: string): string {
  return name
    .toLowerCase()
    .replace(/ä/g, 'ae').replace(/ö/g, 'oe').replace(/ü/g, 'ue').replace(/ß/g, 'ss')
    .normalize('NFKD').replace(/[̀-ͯ]/g, '')
    .replace(/[^a-z0-9]+/g, '-')
    .replace(/^-+|-+$/g, '')
    .slice(0, 64)
    .replace(/-+$/, '');
}

// ───────────── Changelog ─────────────

export interface ChangelogEntry {
  versionId: number;
  versionNumber: number;
  /** ISO-8601, UTC */
  at: string;
  instanceId: number;
  instanceName: string;
  workflowId: number;
  n8nWorkflowId: string;
  workflowName: string;
  workflowDeleted: boolean;
  tags: string[];
  /** Versionsnachricht (Warum); null = Warum offen */
  message: string | null;
  messageSource: MessageSource | null;
  messageAt: string | null;
  /** Was: von FlowVault erkannt */
  summary: ChangeSummary;
  /** Was: KI-Text, falls erzeugt */
  aiTitle: string | null;
  aiDetails: string[];
}

export interface Changelog {
  generatedAt: string;
  entries: ChangelogEntry[];
  /** Weitere, ältere Einträge vorhanden */
  truncated: boolean;
}

/** Was in einer Zeile, ohne Übersetzungskatalog (für Markdown und Agents). */
export function describeSummaryPlain(s: ChangeSummary, lang: 'de' | 'en' = 'de'): string {
  const de = lang === 'de';
  const q = (n: string) => (de ? `„${n}“` : `"${n}"`);
  const parts: string[] = [];
  if (s.initial) parts.push(de ? 'Erste Version' : 'First version');
  if (s.restoredFrom) parts.push(de ? `Wiederhergestellt aus v${s.restoredFrom}` : `Restored from v${s.restoredFrom}`);
  if (s.nameChanged) parts.push(de ? `Umbenannt in ${q(s.nameChanged.to)}` : `Renamed to ${q(s.nameChanged.to)}`);
  if (s.activeChanged !== undefined) parts.push(s.activeChanged ? (de ? 'Aktiviert' : 'Activated') : de ? 'Deaktiviert' : 'Deactivated');
  if (!s.initial) {
    for (const n of s.added) parts.push(de ? `${q(n)} hinzugefügt` : `${q(n)} added`);
    for (const n of s.removed) parts.push(de ? `${q(n)} entfernt` : `${q(n)} removed`);
    for (const n of s.modified) parts.push(de ? `${q(n)} geändert` : `${q(n)} changed`);
    for (const r of s.renamed) parts.push(de ? `${q(r.from)} → ${q(r.to)}` : `${q(r.from)} → ${q(r.to)}`);
  }
  const conn = s.connectionsAdded + s.connectionsRemoved;
  if (conn && !s.initial) parts.push(de ? `${conn} Verbindung(en) geändert` : `${conn} connection(s) changed`);
  if (s.settingsChanged) parts.push(de ? 'Einstellungen geändert' : 'Settings changed');
  if (s.tagsChanged) parts.push(de ? 'Tags geändert' : 'Tags changed');
  if (s.pinDataChanged) parts.push(de ? 'Testdaten geändert' : 'Pinned data changed');
  if (s.moved.length && !parts.length) parts.push(de ? 'Nodes verschoben' : 'Nodes moved');
  return parts.join(' · ') || (de ? 'Keine inhaltliche Änderung' : 'No content change');
}

/** Changelog als Markdown, neueste Einträge zuerst. */
export function renderChangelogMarkdown(
  log: Pick<Changelog, 'entries'>,
  opts: { title?: string; lang?: 'de' | 'en' } = {},
): string {
  const de = (opts.lang ?? 'de') === 'de';
  const out: string[] = [`# ${opts.title ?? 'Changelog'}`, ''];
  if (!log.entries.length) out.push(de ? '_Noch keine Änderungen._' : '_No changes yet._', '');
  for (const e of log.entries) {
    const day = e.at.slice(0, 10);
    const title = messageTitle(e.message) || e.aiTitle || describeSummaryPlain(e.summary, de ? 'de' : 'en');
    out.push(`## ${day} · ${e.workflowName}: ${title}`);
    const prev = e.versionNumber > 1 ? `v${e.versionNumber - 1} → ` : '';
    const meta = [`${prev}v${e.versionNumber}`, e.instanceName];
    if (e.messageSource) meta.push(e.messageSource);
    if (e.workflowDeleted) meta.push(de ? 'Workflow gelöscht' : 'workflow deleted');
    out.push(meta.join(' · '), '');
    const body = messageBody(e.message);
    if (!e.message) out.push(de ? 'Warum: offen' : 'Why: open', '');
    else if (body) out.push(body, '');
    out.push(`${de ? 'Was' : 'What'}: ${describeSummaryPlain(e.summary, de ? 'de' : 'en')}`);
    for (const d of e.aiDetails) out.push(`- ${d}`);
    out.push('');
  }
  return `${out.join('\n').trimEnd()}\n`;
}
