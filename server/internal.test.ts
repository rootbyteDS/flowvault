/** Interne API: Das Token des MCP-Dienstes darf nur lesen und erreicht keine Workflow-Inhalte und nicht n8n. */
import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import type { AddressInfo } from 'node:net';
import type { Server } from 'node:http';
import express from 'express';

const directory = fs.mkdtempSync(path.join(os.tmpdir(), 'flowvault-internal-'));
const saved = { ...process.env };
const SECRET = 'SNAPSHOT-CANARY-k9f2x7q1';

// Nachgebauter Health-Dienst: merkt sich, was ankommt
const healthCalls: { url: string; method: string; token: unknown }[] = [];
const healthApp = express();
healthApp.use((req, res) => {
  healthCalls.push({ url: req.url, method: req.method, token: req.headers['x-internal-token'] });
  res.json({ ok: true });
});

let healthServer: Server;
let coreServer: Server;
let base: string;

async function listen(app: express.Express) {
  const server = app.listen(0, '127.0.0.1');
  await new Promise<void>((resolve) => server.once('listening', resolve));
  return server;
}

before(async () => {
  healthServer = await listen(healthApp);
  Object.assign(process.env, {
    DATA_DIR: directory,
    APP_SECRET: 'test-only-internal-key',
    INTERNAL_TOKEN: 'internal-test-token',
    MCP_TOKEN: 'mcp-test-token',
    NOTIFY_TOKEN: 'notify-test-token',
    HEALTH_URL: `http://127.0.0.1:${(healthServer.address() as AddressInfo).port}`,
  });
  const { db } = await import('./db.ts');
  const { internalRouter } = await import('./internal.ts');
  const now = Date.now();
  db.prepare(`INSERT INTO instances (id, name, base_url, api_key_enc, sync_interval, last_sync_at, last_sync_ok, last_sync_error, created_at)
    VALUES (1, 'Prod', 'https://n8n.example.com', 'enc', 15, ?, 0, 'boom', ?)`).run(now, now);
  db.prepare(`INSERT INTO workflows (id, instance_id, n8n_id, name, active, node_count, version_count, first_seen_at, last_seen_at, last_change_at)
    VALUES (10, 1, 'wfA', 'Sync', 1, 3, 1, ?, ?, ?)`).run(now, now, now);
  db.prepare(`INSERT INTO versions (id, workflow_id, number, hash, snapshot, summary, message, ai_summary, created_at)
    VALUES (100, 10, 1, 'h', ?, ?, ?, ?, ?)`).run(Buffer.from(SECRET), JSON.stringify({ note: SECRET }), SECRET, JSON.stringify({ title: SECRET }), now);
  db.prepare("INSERT INTO events (instance_id, workflow_id, version_id, kind, detail, created_at) VALUES (1, 10, 100, 'changed', ?, ?)").run(SECRET, now);
  db.prepare("INSERT INTO events (instance_id, kind, detail, created_at) VALUES (1, 'sync_error', 'boom', ?)").run(now);

  const app = express();
  app.use(express.json());
  app.use('/internal', internalRouter);
  app.use((err: Error & { status?: number }, _req: express.Request, res: express.Response, _next: express.NextFunction) => {
    res.status(err.status ?? 500).json({ error: err.message });
  });
  coreServer = await listen(app);
  base = `http://127.0.0.1:${(coreServer.address() as AddressInfo).port}/internal`;
});

after(async () => {
  await Promise.all([coreServer, healthServer].map((s) => new Promise<void>((resolve) => s.close(() => resolve()))));
  for (const key of Object.keys(process.env)) if (!(key in saved)) delete process.env[key];
  Object.assign(process.env, saved);
  fs.rmSync(directory, { recursive: true, force: true });
});

const asMcp = (p: string, init: RequestInit = {}) =>
  fetch(`${base}${p}`, { ...init, headers: { 'X-Internal-Token': 'mcp-test-token', 'Content-Type': 'application/json', ...init.headers } });

test('the MCP token is read-only and limited to metadata paths', async () => {
  assert.equal((await asMcp('/instances')).status, 200);
  assert.equal((await asMcp('/workflows')).status, 200);
  assert.equal((await asMcp('/workflows/10/timeline')).status, 200);
  assert.equal((await asMcp('/activity')).status, 200);
  // Ausführungen holt der Core live bei n8n – das darf der MCP-Dienst nicht auslösen
  assert.equal((await asMcp('/instances/1/executions')).status, 403);
  assert.equal((await asMcp('/instances/1/timeline')).status, 403);
  for (const method of ['POST', 'PUT', 'DELETE']) {
    assert.equal((await asMcp('/instances', { method, body: method === 'DELETE' ? undefined : '{}' })).status, 403, method);
    assert.equal((await asMcp('/health/poll', { method, body: method === 'DELETE' ? undefined : '{}' })).status, 403, method);
  }
  assert.equal((await fetch(`${base}/instances`, { headers: { 'X-Internal-Token': 'wrong' } })).status, 401);
});

test('metadata answers carry no workflow content', async () => {
  const instances = (await (await asMcp('/instances')).json()) as Record<string, unknown>[];
  assert.deepEqual(Object.keys(instances[0]!), ['id', 'name', 'color', 'enabled', 'sync_interval', 'last_sync_at', 'last_sync_ok', 'last_sync_error']);

  const workflowsText = await (await asMcp('/workflows')).text();
  assert.ok(!workflowsText.includes(SECRET));
  assert.deepEqual(Object.keys(JSON.parse(workflowsText)[0]), [
    'id', 'instance_id', 'n8n_id', 'name', 'active', 'archived', 'deleted_at', 'node_count', 'version_count', 'last_change_at',
  ]);
  assert.ok(!(await (await asMcp('/workflows/10/timeline')).text()).includes(SECRET));

  const activityText = await (await asMcp('/activity')).text();
  assert.ok(!activityText.includes(SECRET), 'no commit message, change summary or AI text');
  const activity = JSON.parse(activityText) as { kind: string; detail: string | null }[];
  assert.deepEqual(activity.map((e) => [e.kind, e.detail]), [['sync_error', 'boom'], ['changed', null]]);
});

test('health reads are passed on with the internal token, writes and unknown paths are not', async () => {
  healthCalls.length = 0;
  assert.equal((await asMcp('/health/status')).status, 200);
  assert.equal((await asMcp('/health/alerts?status=all&evil=1')).status, 200);
  assert.equal((await asMcp('/health/executions/failures?hours=24&instances=1,2')).status, 200);
  assert.equal((await asMcp('/health/workflows/10')).status, 200);
  assert.equal((await asMcp('/health/settings')).status, 404);
  assert.equal((await asMcp('/health/poll')).status, 404);
  assert.equal((await asMcp('/health/alerts/1/dismiss')).status, 404);
  assert.deepEqual(healthCalls.map((c) => `${c.method} ${c.url}`), [
    'GET /v1/status',
    'GET /v1/alerts?status=open',
    'GET /v1/executions/failures?hours=24&instances=1%2C2',
    'GET /v1/workflows/10',
  ]);
  assert.ok(healthCalls.every((c) => c.token === 'internal-test-token'));
});

test('the MCP service gets a fixed environment without the app secret or internal token', async () => {
  const { mcpEnv, notifyEnv } = await import('./services.ts');
  const env = mcpEnv(4000, { PATH: '/bin', APP_SECRET: 'x', INTERNAL_TOKEN: 'y', ADMIN_PASSWORD: 'z', UPDATE_WEBHOOK_TOKEN: 'w', DEFAULT_LANGUAGE: 'en' });
  assert.deepEqual(Object.keys(env).sort(), ['CORE_URL', 'DEFAULT_LANGUAGE', 'MCP_DATA_DIR', 'MCP_HOST', 'MCP_PORT', 'MCP_TOKEN', 'PATH']);
  assert.equal(env.MCP_TOKEN, 'mcp-test-token');

  const nEnv = notifyEnv(4000, { PATH: '/bin', APP_SECRET: 'x', INTERNAL_TOKEN: 'y', MCP_TOKEN: 'm', ADMIN_PASSWORD: 'z', DEFAULT_LANGUAGE: 'en' });
  assert.deepEqual(Object.keys(nEnv).sort(), ['CORE_URL', 'DEFAULT_LANGUAGE', 'NOTIFY_DATA_DIR', 'NOTIFY_HOST', 'NOTIFY_PORT', 'NOTIFY_TOKEN', 'PATH']);
  assert.equal(nEnv.NOTIFY_TOKEN, 'notify-test-token');
});

test('the Notify token can read metadata and dismiss alerts, but cannot access n8n or ingest', async () => {
  const asNotify = (p: string, init: RequestInit = {}) =>
    fetch(`${base}${p}`, { ...init, headers: { 'X-Internal-Token': 'notify-test-token', 'Content-Type': 'application/json', ...init.headers } });
  assert.equal((await asNotify('/instances')).status, 200);
  assert.equal((await asNotify('/health/alerts')).status, 200);
  assert.equal((await asNotify('/health/alerts/1/dismiss', { method: 'POST', body: '{}' })).status, 200);
  assert.equal((await asNotify('/workflows/10/rollback-preview?versionId=100')).status, 200);
  // Rollback ohne gültige ECDSA-Gerätesignatur lehnt der Core selbst ab
  assert.equal(
    (await asNotify('/actions/rollback', {
      method: 'POST',
      body: JSON.stringify({
        challengeId: 'c1',
        nonce: 'n1',
        deviceId: 1,
        workflowId: 10,
        targetVersionId: 100,
        signingPublicKey: 'invalid',
        signature: 'invalid',
      }),
    })).status,
    403,
  );
  assert.equal((await asNotify('/instances/1/executions')).status, 403);
  assert.equal((await asNotify('/notify/ingest', { method: 'POST', body: '{}' })).status, 403);
});

test('the MCP token reads customers and the change log and may only write a why', async () => {
  const { db } = await import('./db.ts');
  db.prepare(`INSERT INTO customers (name, slug, tag, instances, created_at) VALUES ('Prozess Fabrik', 'pf', 'kunde:pf', '[1]', ?)`).run(Date.now());
  db.prepare(`UPDATE workflows SET tags = '["kunde:pf"]' WHERE id = 10`).run();

  const customers = (await (await asMcp('/customers')).json()) as { slug: string; tag: string; instances: number[] }[];
  assert.deepEqual(customers.map((c) => [c.slug, c.tag, c.instances]), [['pf', 'kunde:pf', [1]]]);

  const log = (await (await asMcp('/changelog?customer=pf')).json()) as { entries: { versionNumber: number; messageSource: string | null }[] };
  assert.deepEqual(log.entries.map((e) => [e.versionNumber, e.messageSource]), [[1, 'manual']]);
  assert.equal((await asMcp('/changelog?customer=unknown')).status, 404);
  assert.equal(((await (await asMcp('/changelog?instances=2')).json()) as { entries: unknown[] }).entries.length, 0, 'token scope applies');
  assert.equal(((await (await asMcp('/changelog?tag=kunde%3Apf')).json()) as { entries: unknown[] }).entries.length, 1);
  assert.equal(((await (await asMcp('/changelog?tag=kunde%3Aother')).json()) as { entries: unknown[] }).entries.length, 0);

  const annotate = (body: object) => asMcp('/versions/annotate', { method: 'POST', body: JSON.stringify(body) });
  // Bestimmte Version: kein Abruf bei n8n, vorhandene Nachricht bleibt und wird ergänzt
  const r1 = await annotate({ instanceId: 1, n8nWorkflowId: 'wfA', versionNumber: 1, message: 'Dedupe\n\nForm fires twice', source: 'agent:Codex' });
  assert.equal(r1.status, 200);
  const out1 = (await r1.json()) as { versionNumber: number; refreshed: boolean; message: string };
  assert.equal(out1.versionNumber, 1);
  assert.equal(out1.refreshed, false);
  assert.equal(out1.message, `${SECRET}\n\n---\n\nDedupe\n\nForm fires twice`);
  const row = db.prepare('SELECT message_source FROM versions WHERE id = 100').get() as { message_source: string | null };
  assert.equal(row.message_source, 'manual', 'the first author stays visible');

  // Neueste Version: n8n nicht erreichbar → trotzdem beschriftet, mit Hinweis
  const r2 = await annotate({ instanceId: 1, n8nWorkflowId: 'wfA', message: 'Second why', source: 'agent:Codex' });
  assert.equal(r2.status, 200);
  const out2 = (await r2.json()) as { refreshed: boolean; refreshError: string | null };
  assert.equal(out2.refreshed, false);
  assert.ok(out2.refreshError);

  assert.equal((await annotate({ instanceId: 1, n8nWorkflowId: 'wfA', message: 'x', source: 'manual' })).status, 400, 'agents only');
  assert.equal((await annotate({ instanceId: 1, n8nWorkflowId: 'wfA', message: ' ', source: 'agent:A' })).status, 400);
  assert.equal((await annotate({ instanceId: 1, n8nWorkflowId: 'nope', versionNumber: 1, message: 'x', source: 'agent:A' })).status, 404);
  assert.equal((await annotate({ instanceId: 1, n8nWorkflowId: 'wfA', message: 'x', source: 'agent:A', allowedInstances: [2] })).status, 403);

  // Sonst bleibt alles gesperrt
  for (const method of ['PUT', 'DELETE']) assert.equal((await asMcp('/versions/annotate', { method, body: method === 'PUT' ? '{}' : undefined })).status, 403);
  assert.equal((await asMcp('/changelog', { method: 'POST', body: '{}' })).status, 403);
  assert.equal((await asMcp('/customers', { method: 'POST', body: '{}' })).status, 403);
});
