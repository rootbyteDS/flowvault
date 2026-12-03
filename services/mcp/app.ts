/**
 * HTTP-Seite des MCP-Dienstes. Als Fabrik, damit Tests ihn ohne festen Port und mit einem
 * nachgebauten Core starten können.
 *
 * - `/mcp` – MCP über HTTP (Spezifikation 2026-07-28, Clients von 2025 zustandslos). Nur über den Core
 *   erreichbar: Der Core schickt sein MCP-Token mit, der Agent sein eigenes `fv_mcp_…`-Token.
 * - `/v1/admin/*` – Verwaltung für die Oberfläche (über den Core, nach Login).
 * - `/v1/agent/*` – Changelog lesen und das Warum schreiben als schlichte HTTP-API, mit demselben Agent-Token.
 *   Nur für Tokens mit der Berechtigung „Änderungsnotizen“. Antworten wie die gleichnamigen MCP-Tools.
 */
import crypto from 'node:crypto';
import express, { type NextFunction, type Request, type Response } from 'express';
import { createMcpHandler } from '@modelcontextprotocol/server';
import { HttpError, requestT } from '../../shared/i18n/server.ts';
import { renderError } from '../../shared/i18n/index.ts';
import type { CoreClient } from './core.ts';
import type { Scope, Store } from './store.ts';
import { ToolError, annotateVersion, buildServer, getChangelog, listCustomersTool, listInstancesTool, NOTES_INPUTS } from './tools.ts';
import { renderChangelogMarkdown, type ChangelogEntry, type MessageSource } from '../../shared/changelog.ts';

function sameSecret(given: unknown, expected: string) {
  if (typeof given !== 'string' || !expected) return false;
  const h = (s: string) => crypto.createHash('sha256').update(s).digest();
  return crypto.timingSafeEqual(h(given), h(expected));
}

export function createApp(opts: { store: Store; core: CoreClient; serviceToken: () => string; version: string }) {
  const { store, core } = opts;
  const app = express();
  app.disable('x-powered-by');
  app.use(express.json({ limit: '100kb' }));

  app.get('/healthz', (_req, res) => res.json({ ok: true }));

  // Alles außer /healthz nur mit dem Token, das auch der Core kennt
  app.use((req, res, next) => {
    if (sameSecret(req.headers['x-internal-token'], opts.serviceToken())) return next();
    res.status(401).json({ error: requestT(req)('errors.http.internalToken') });
  });

  // ───────────── Verwaltung ─────────────

  app.get('/v1/admin', (_req, res) => res.json(store.state()));
  app.put('/v1/admin', (req, res) => {
    if (typeof req.body?.enabled === 'boolean') store.setEnabled(req.body.enabled);
    res.json(store.state());
  });
  app.post('/v1/admin/tokens', (req, res) => res.json(store.create(req.body ?? {})));
  app.delete('/v1/admin/tokens/:id', (req, res) => {
    const id = Number(req.params.id);
    if (!Number.isSafeInteger(id) || !store.revoke(id)) throw new HttpError(404, 'errors.mcp.tokenNotFound');
    res.json({ ok: true });
  });

  // ───────────── HTTP-API für Agents (Änderungsnotizen) ─────────────

  const agentScope = (req: Request, res: Response): Scope | null => {
    if (!store.enabled()) {
      res.status(404).json({ error: 'Agent access is disabled in FlowVault settings' });
      return null;
    }
    const scope = store.authenticate(req.headers.authorization);
    if (!scope) {
      res.setHeader('WWW-Authenticate', 'Bearer');
      res.status(401).json({ error: 'Missing or invalid FlowVault agent token' });
      return null;
    }
    if (!scope.notes) {
      res.status(403).json({ error: 'This token may not read or write change notes. Create a token with "change notes" permission.' });
      return null;
    }
    return scope;
  };

  async function agentRun(res: Response, fn: () => Promise<unknown>) {
    try {
      const out = await fn();
      if (typeof out === 'string') res.type('text/markdown; charset=utf-8').send(out);
      else res.json(out);
    } catch (e) {
      if (e instanceof ToolError) return void res.status(400).json({ error: e.message });
      if (e && typeof e === 'object' && 'issues' in e) return void res.status(400).json({ error: 'Invalid input', issues: (e as { issues: unknown }).issues });
      console.error('[agent]', e instanceof Error ? e.message : e);
      res.status(502).json({ error: 'FlowVault could not process this request right now. Try again later.' });
    }
  }

  const str = (v: unknown) => (typeof v === 'string' && v !== '' ? v : undefined);

  app.get('/v1/agent/instances', (req, res) => {
    const scope = agentScope(req, res);
    if (scope) void agentRun(res, () => listInstancesTool(core, scope));
  });

  app.get('/v1/agent/customers', (req, res) => {
    const scope = agentScope(req, res);
    if (scope) void agentRun(res, () => listCustomersTool(core, scope));
  });

  app.get('/v1/agent/changelog', (req, res) => {
    const scope = agentScope(req, res);
    if (!scope) return;
    void agentRun(res, async () => {
      const q = req.query;
      const args = NOTES_INPUTS.get_changelog.parse({
        customer: str(q.customer),
        tag: str(q.tag),
        instanceId: str(q.instanceId) === undefined ? undefined : Number(q.instanceId),
        n8nWorkflowId: str(q.n8nWorkflowId),
        since: str(q.since),
        openOnly: q.open === 'true' || q.open === '1' || undefined,
        limit: str(q.limit) === undefined ? undefined : Number(q.limit),
      });
      const out = await getChangelog(core, scope, args);
      if (q.format !== 'md') return out;
      const entries: ChangelogEntry[] = out.entries.map((e) => ({
        ...e,
        message: e.why,
        messageSource: e.whySource as MessageSource | null,
        messageAt: null,
      }));
      return renderChangelogMarkdown({ entries }, { title: str(q.title)?.slice(0, 200), lang: q.lang === 'en' ? 'en' : 'de' });
    });
  });

  app.post('/v1/agent/annotate', (req, res) => {
    const scope = agentScope(req, res);
    if (scope) void agentRun(res, () => annotateVersion(core, scope, NOTES_INPUTS.annotate_version.parse(req.body ?? {})));
  });

  // ───────────── MCP ─────────────

  const handler = createMcpHandler((ctx) => buildServer(core, ctx.authInfo?.extra as unknown as Scope, opts.version));

  app.post('/mcp', async (req, res) => {
    if (!store.enabled()) return void res.status(404).json({ error: 'MCP access is disabled in FlowVault settings' });
    const scope = store.authenticate(req.headers.authorization);
    if (!scope) {
      res.setHeader('WWW-Authenticate', 'Bearer');
      return void res.status(401).json({ error: 'Missing or invalid FlowVault MCP token' });
    }
    const headers = new Headers();
    for (const [k, v] of Object.entries(req.headers)) if (typeof v === 'string' && k !== 'x-internal-token' && k !== 'authorization') headers.set(k, v);
    const r = await handler.fetch(new Request('http://127.0.0.1/mcp', { method: 'POST', headers }), {
      parsedBody: req.body,
      authInfo: { token: '', clientId: scope.name, scopes: ['read'], extra: { ...scope } },
    });
    res.status(r.status);
    r.headers.forEach((v, k) => res.setHeader(k, v));
    res.send(Buffer.from(await r.arrayBuffer()));
  });
  // Kein Server-Push und keine Sitzungen: GET (SSE) und DELETE gibt es nicht
  app.all('/mcp', (_req, res) => {
    res.setHeader('Allow', 'POST');
    res.status(405).json({ error: 'Method not allowed' });
  });

  app.use((req, res) => {
    res.status(404).json({ error: requestT(req)('errors.http.unknownEndpoint') });
  });

  app.use((err: Error & { status?: number; type?: string }, req: Request, res: Response, _next: NextFunction) => {
    const status = err.status || (err.type === 'entity.parse.failed' ? 400 : 500);
    if (status >= 500) console.error(err);
    const tr = requestT(req);
    res.status(status).json({ error: status >= 500 ? tr('errors.http.internal') : renderError(err, tr) });
  });

  return app;
}
