/**
 * Kunden, Changelog und Versionsnachrichten von Agents.
 *
 * - Kunden: Ein n8n-Tag ordnet Workflows einem Kunden zu, optional nur auf bestimmten Instanzen.
 * - Changelog: Versionen mit Was (ChangeSummary, KI-Text) und Warum (Versionsnachricht).
 * - Annotate: Ein Agent sichert einen Workflow sofort und schreibt das Warum an die neue Version.
 *   Eine vorhandene Nachricht wird dabei nie überschrieben, nur ergänzt (siehe mergeAgentMessage).
 *
 * Wird von der Oberfläche (/api, Login) und vom MCP-Dienst (/internal, MCP-Token) benutzt.
 */
import { db } from './db.ts';
import { clientFor, getInstance, recordWorkflow } from './sync.ts';
import { HttpError } from '../shared/i18n/server.ts';
import { renderError } from '../shared/i18n/index.ts';
import { t } from '../shared/i18n/server.ts';
import type { ChangeSummary } from '../shared/diff.ts';
import {
  MESSAGE_MAX, SLUG_RE, mergeAgentMessage, normalizeMessage, slugify,
  type Changelog, type ChangelogEntry, type Customer, type MessageSource,
} from '../shared/changelog.ts';

// ───────────────────────── Kunden ─────────────────────────

interface CustomerRow {
  id: number;
  name: string;
  slug: string;
  tag: string;
  instances: string | null;
  created_at: number;
}

const toCustomer = (r: CustomerRow): Customer => ({
  id: r.id,
  name: r.name,
  slug: r.slug,
  tag: r.tag,
  instances: r.instances ? (JSON.parse(r.instances) as number[]) : null,
  createdAt: r.created_at,
});

export function listCustomers(): Customer[] {
  return (db.prepare('SELECT * FROM customers ORDER BY name COLLATE NOCASE').all() as unknown as CustomerRow[]).map(toCustomer);
}

export function getCustomer(ref: number | string): Customer | undefined {
  const row = (typeof ref === 'number'
    ? db.prepare('SELECT * FROM customers WHERE id = ?').get(ref)
    : db.prepare('SELECT * FROM customers WHERE slug = ?').get(ref)) as unknown as CustomerRow | undefined;
  return row ? toCustomer(row) : undefined;
}

function parseCustomerInstances(v: unknown): number[] | null {
  if (v === null || v === undefined || (Array.isArray(v) && !v.length)) return null;
  if (!Array.isArray(v) || v.length > 200 || !v.every((n) => Number.isSafeInteger(n) && n > 0)) {
    throw new HttpError(400, 'errors.customer.invalidInstances');
  }
  const ids = [...new Set(v as number[])].sort((a, b) => a - b);
  for (const id of ids) if (!getInstance(id)) throw new HttpError(400, 'errors.customer.invalidInstances');
  return ids;
}

function customerInput(body: Record<string, unknown>, current?: Customer) {
  const name = String(body.name ?? current?.name ?? '').replace(/\s+/g, ' ').trim();
  if (!name) throw new HttpError(400, 'errors.customer.nameMissing');
  if (name.length > 80) throw new HttpError(400, 'errors.customer.nameTooLong');
  const slug = String(body.slug ?? current?.slug ?? slugify(name)).trim();
  if (!SLUG_RE.test(slug)) throw new HttpError(400, 'errors.customer.slugInvalid');
  const tag = String(body.tag ?? current?.tag ?? '');
  if (!tag.trim()) throw new HttpError(400, 'errors.customer.tagMissing');
  if (tag.length > 100 || tag !== tag.trim()) throw new HttpError(400, 'errors.customer.tagInvalid');
  const instances = body.instances === undefined ? (current?.instances ?? null) : parseCustomerInstances(body.instances);
  const taken = db.prepare('SELECT id FROM customers WHERE slug = ?').get(slug) as { id: number } | undefined;
  if (taken && taken.id !== current?.id) throw new HttpError(409, 'errors.customer.slugTaken', { slug });
  return { name, slug, tag, instances };
}

export function createCustomer(body: Record<string, unknown>, now = Date.now()): Customer {
  const c = customerInput(body);
  const r = db
    .prepare('INSERT INTO customers (name, slug, tag, instances, created_at) VALUES (?,?,?,?,?)')
    .run(c.name, c.slug, c.tag, c.instances ? JSON.stringify(c.instances) : null, now);
  return getCustomer(Number(r.lastInsertRowid))!;
}

export function updateCustomer(id: number, body: Record<string, unknown>): Customer {
  const current = getCustomer(id);
  if (!current) throw new HttpError(404, 'errors.customer.notFound');
  const c = customerInput(body, current);
  db.prepare('UPDATE customers SET name=?, slug=?, tag=?, instances=? WHERE id=?').run(
    c.name, c.slug, c.tag, c.instances ? JSON.stringify(c.instances) : null, id,
  );
  return getCustomer(id)!;
}

export function deleteCustomer(id: number): boolean {
  return db.prepare('DELETE FROM customers WHERE id = ?').run(id).changes > 0;
}

/** SQL-Bedingung „Workflow gehört zum Kunden“ für einen Join mit `workflows w`. */
export function customerCondition(c: Customer): { sql: string; params: (string | number)[] } {
  let sql = 'EXISTS (SELECT 1 FROM json_each(w.tags) WHERE json_each.value = ?)';
  const params: (string | number)[] = [c.tag];
  if (c.instances) {
    sql += ` AND w.instance_id IN (${c.instances.map(() => '?').join(',')})`;
    params.push(...c.instances);
  }
  return { sql, params };
}

// ───────────────────────── Changelog ─────────────────────────

export interface ChangelogQuery {
  customer?: Customer;
  /** Nur Workflows mit diesem n8n-Tag */
  tag?: string;
  instanceId?: number;
  workflowId?: number;
  n8nWorkflowId?: string;
  /** Nur Versionen ab diesem Zeitpunkt (ms) */
  since?: number;
  /** Nur Versionen ohne Nachricht (Warum offen) */
  open?: boolean;
  limit?: number;
  /** Instanz-Beschränkung eines Agent-Tokens; null = alle */
  allowedInstances?: number[] | null;
}

interface ChangelogRow {
  id: number;
  number: number;
  created_at: number;
  message: string | null;
  message_source: string | null;
  message_at: number | null;
  summary: string;
  ai_summary: string | null;
  workflow_id: number;
  n8n_id: string;
  workflow_name: string;
  deleted_at: number | null;
  tags: string;
  instance_id: number;
  instance_name: string;
}

export function changelog(q: ChangelogQuery, now = Date.now()): Changelog {
  const where: string[] = [];
  const params: (string | number)[] = [];
  if (q.customer) {
    const c = customerCondition(q.customer);
    where.push(c.sql);
    params.push(...c.params);
  }
  if (q.tag !== undefined) {
    where.push('EXISTS (SELECT 1 FROM json_each(w.tags) WHERE json_each.value = ?)');
    params.push(q.tag);
  }
  if (q.instanceId !== undefined) {
    where.push('w.instance_id = ?');
    params.push(q.instanceId);
  }
  if (q.workflowId !== undefined) {
    where.push('w.id = ?');
    params.push(q.workflowId);
  }
  if (q.n8nWorkflowId !== undefined) {
    where.push('w.n8n_id = ?');
    params.push(q.n8nWorkflowId);
  }
  if (q.since !== undefined) {
    where.push('v.created_at >= ?');
    params.push(q.since);
  }
  if (q.open) where.push("(v.message IS NULL OR v.message = '')");
  if (q.allowedInstances) {
    where.push(q.allowedInstances.length ? `w.instance_id IN (${q.allowedInstances.map(() => '?').join(',')})` : '0');
    params.push(...q.allowedInstances);
  }
  const limit = Math.max(1, Math.min(1000, q.limit ?? 100));
  params.push(limit + 1);
  const rows = db
    .prepare(
      `SELECT v.id, v.number, v.created_at, v.message, v.message_source, v.message_at, v.summary, v.ai_summary,
              w.id AS workflow_id, w.n8n_id, w.name AS workflow_name, w.deleted_at, w.tags,
              i.id AS instance_id, i.name AS instance_name
         FROM versions v
         JOIN workflows w ON w.id = v.workflow_id
         JOIN instances i ON i.id = w.instance_id
        ${where.length ? `WHERE ${where.join(' AND ')}` : ''}
        ORDER BY v.created_at DESC, v.id DESC LIMIT ?`,
    )
    .all(...params) as unknown as ChangelogRow[];
  return {
    generatedAt: new Date(now).toISOString(),
    entries: rows.slice(0, limit).map(toEntry),
    truncated: rows.length > limit,
  };
}

function toEntry(r: ChangelogRow): ChangelogEntry {
  const ai = r.ai_summary ? (JSON.parse(r.ai_summary) as { title?: string; details?: string[] }) : null;
  return {
    versionId: r.id,
    versionNumber: r.number,
    at: new Date(r.created_at).toISOString(),
    instanceId: r.instance_id,
    instanceName: r.instance_name,
    workflowId: r.workflow_id,
    n8nWorkflowId: r.n8n_id,
    workflowName: r.workflow_name,
    workflowDeleted: r.deleted_at !== null,
    tags: JSON.parse(r.tags) as string[],
    message: r.message || null,
    messageSource: (r.message_source as MessageSource | null) ?? (r.message ? 'manual' : null),
    messageAt: r.message_at ? new Date(r.message_at).toISOString() : null,
    summary: JSON.parse(r.summary) as ChangeSummary,
    aiTitle: ai?.title ?? null,
    aiDetails: ai?.details ?? [],
  };
}

// ───────────────────────── Versionsnachricht ─────────────────────────

/** Nachricht aus der Oberfläche: ersetzt die bisherige vollständig. */
export function setManualMessage(versionId: number, text: unknown, now = Date.now()) {
  const msg = normalizeMessage(text);
  const r = db
    .prepare('UPDATE versions SET message = ?, message_source = ?, message_at = ? WHERE id = ?')
    .run(msg || null, msg ? 'manual' : null, msg ? now : null, versionId);
  if (!r.changes) throw new HttpError(404, 'errors.version.notFound');
}

export interface AnnotateInput {
  instanceId: number;
  n8nWorkflowId: string;
  message: string;
  source: MessageSource;
  /** Bestimmte Version beschriften (z. B. ein nachgereichtes Warum); ohne: Workflow sofort sichern und neueste Version */
  versionNumber?: number;
  /** Instanz-Beschränkung eines Agent-Tokens; null = alle */
  allowedInstances?: number[] | null;
}

export interface AnnotateResult {
  workflowId: number;
  n8nWorkflowId: string;
  workflowName: string;
  versionId: number;
  versionNumber: number;
  /** Beim sofortigen Sichern ist eine neue Version entstanden */
  newVersion: boolean;
  /** Der Workflow wurde vor dem Beschriften frisch aus n8n geladen */
  refreshed: boolean;
  refreshError: string | null;
  message: string;
  summary: ChangeSummary;
}

export async function annotate(input: AnnotateInput, now = Date.now()): Promise<AnnotateResult> {
  const text = normalizeMessage(input.message);
  if (!text) throw new HttpError(400, 'errors.annotate.messageMissing');
  const n8nId = String(input.n8nWorkflowId ?? '').trim();
  if (!n8nId || n8nId.length > 100) throw new HttpError(400, 'errors.annotate.workflowMissing');
  if (input.allowedInstances && !input.allowedInstances.includes(input.instanceId)) {
    throw new HttpError(403, 'errors.annotate.instanceForbidden');
  }
  const inst = getInstance(input.instanceId);
  if (!inst) throw new HttpError(404, 'errors.instance.notFound');

  let refreshed = false;
  let newVersion = false;
  let refreshError: string | null = null;
  if (input.versionNumber === undefined) {
    try {
      const fresh = await clientFor(inst).getWorkflow(n8nId);
      newVersion = recordWorkflow(inst, fresh) !== null;
      refreshed = true;
    } catch (e) {
      refreshError = renderError(e, t);
    }
  }

  const wf = db.prepare('SELECT id, name FROM workflows WHERE instance_id = ? AND n8n_id = ?').get(inst.id, n8nId) as
    | { id: number; name: string }
    | undefined;
  if (!wf) {
    if (refreshError) throw new HttpError(502, { raw: refreshError });
    throw new HttpError(404, 'errors.annotate.workflowNotFound', { id: n8nId });
  }
  const version = (input.versionNumber === undefined
    ? db.prepare('SELECT id, number, message, message_source, summary FROM versions WHERE workflow_id = ? ORDER BY number DESC LIMIT 1').get(wf.id)
    : db.prepare('SELECT id, number, message, message_source, summary FROM versions WHERE workflow_id = ? AND number = ?').get(wf.id, input.versionNumber)) as
    | { id: number; number: number; message: string | null; message_source: string | null; summary: string }
    | undefined;
  if (!version) throw new HttpError(404, 'errors.version.notFound');

  const merged = mergeAgentMessage(version.message, text).slice(0, MESSAGE_MAX);
  if (merged !== (version.message ?? '')) {
    // Die Quelle nennt, wer zuerst geschrieben hat; ein angehängter Agent-Text ändert sie nicht
    const source = version.message ? (version.message_source ?? 'manual') : input.source;
    db.prepare('UPDATE versions SET message = ?, message_source = ?, message_at = ? WHERE id = ?').run(merged, source, now, version.id);
  }
  return {
    workflowId: wf.id,
    n8nWorkflowId: n8nId,
    workflowName: wf.name,
    versionId: version.id,
    versionNumber: version.number,
    newVersion,
    refreshed,
    refreshError,
    message: merged,
    summary: JSON.parse(version.summary) as ChangeSummary,
  };
}

// ───────────────────────── Query-Parameter ─────────────────────────

const int = (v: unknown) => {
  const n = Number(v);
  if (!Number.isSafeInteger(n)) throw new HttpError(400, 'errors.http.invalidNumber');
  return n;
};

/** Changelog-Filter aus Query-Parametern (Oberfläche und interne API). */
export function changelogQueryFrom(query: Record<string, unknown>): ChangelogQuery {
  const q: ChangelogQuery = {};
  const customer = query.customer;
  if (typeof customer === 'string' && customer) {
    q.customer = /^\d+$/.test(customer) ? getCustomer(Number(customer)) : getCustomer(customer);
    if (!q.customer) throw new HttpError(404, 'errors.customer.notFound');
  }
  if (typeof query.tag === 'string' && query.tag) q.tag = query.tag.slice(0, 100);
  if (query.instance !== undefined && query.instance !== '') q.instanceId = int(query.instance);
  if (query.workflow !== undefined && query.workflow !== '') q.workflowId = int(query.workflow);
  if (typeof query.n8nWorkflowId === 'string' && query.n8nWorkflowId) q.n8nWorkflowId = query.n8nWorkflowId.slice(0, 100);
  if (typeof query.since === 'string' && query.since) {
    const ms = /^\d+$/.test(query.since) ? Number(query.since) : Date.parse(query.since);
    if (!Number.isFinite(ms)) throw new HttpError(400, 'errors.http.invalidNumber');
    q.since = ms;
  }
  if (query.open === 'true' || query.open === '1') q.open = true;
  if (query.limit !== undefined && query.limit !== '') q.limit = int(query.limit);
  return q;
}
