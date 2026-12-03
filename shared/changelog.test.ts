import assert from 'node:assert/strict';
import { test } from 'node:test';
import {
  MESSAGE_MAX, describeSummaryPlain, mergeAgentMessage, messageBody, messageTitle, normalizeMessage, renderChangelogMarkdown, slugify,
  type ChangelogEntry,
} from './changelog.ts';
import type { ChangeSummary } from './diff.ts';

const summary = (over: Partial<ChangeSummary> = {}): ChangeSummary => ({
  added: [], removed: [], modified: [], renamed: [], moved: [], connectionsAdded: 0, connectionsRemoved: 0,
  settingsChanged: false, tagsChanged: false, pinDataChanged: false, nodeCount: 3, ...over,
});

test('git-style messages: first non-empty line is the title, the rest the body', () => {
  const msg = '\n  Dedupe leads  \n\nThe form fires twice.\nSecond line.';
  assert.equal(messageTitle(msg), 'Dedupe leads');
  assert.equal(messageBody(msg), 'The form fires twice.\nSecond line.');
  assert.equal(messageTitle(null), '');
  assert.equal(messageBody('Only a title'), '');
});

test('messages are normalized and capped', () => {
  assert.equal(normalizeMessage('a\r\nb\rc  '), 'a\nb\nc');
  assert.equal(normalizeMessage('x'.repeat(MESSAGE_MAX + 50)).length, MESSAGE_MAX);
  assert.equal(normalizeMessage(undefined), '');
});

test('an agent never overwrites an existing message', () => {
  assert.equal(mergeAgentMessage(null, 'Why'), 'Why');
  assert.equal(mergeAgentMessage('', ' Why '), 'Why');
  assert.equal(mergeAgentMessage('Manual note', 'Agent why'), 'Manual note\n\n---\n\nAgent why');
  assert.equal(mergeAgentMessage('Manual note', 'Manual note'), 'Manual note', 'same text is not repeated');
  const twice = mergeAgentMessage(mergeAgentMessage('Manual', 'Agent'), 'Agent');
  assert.equal(twice, 'Manual\n\n---\n\nAgent', 'retried agent call is idempotent');
  assert.equal(messageTitle(mergeAgentMessage('Manual title\n\nbody', 'Agent title')), 'Manual title', 'title stays the first one');
});

test('slugs for customer names', () => {
  assert.equal(slugify('Prozess Fabrik'), 'prozess-fabrik');
  assert.equal(slugify('Müller & Söhne GmbH'), 'mueller-soehne-gmbh');
  assert.equal(slugify('  --Café Crème-- '), 'cafe-creme');
});

test('plain summary text in German and English', () => {
  const s = summary({ added: ['Remove Duplicates'], modified: ['HubSpot'] });
  assert.equal(describeSummaryPlain(s), '„Remove Duplicates“ hinzugefügt · „HubSpot“ geändert');
  assert.equal(describeSummaryPlain(s, 'en'), '"Remove Duplicates" added · "HubSpot" changed');
  assert.equal(describeSummaryPlain(summary({ initial: true, added: ['A'] })), 'Erste Version');
  assert.equal(describeSummaryPlain(summary()), 'Keine inhaltliche Änderung');
});

test('changelog markdown shows what and why, and marks an open why', () => {
  const base: Omit<ChangelogEntry, 'versionId' | 'versionNumber' | 'message' | 'messageSource'> = {
    at: '2026-12-03T10:00:00.000Z', instanceId: 1, instanceName: 'Prozess Fabrik', workflowId: 5, n8nWorkflowId: 'abc',
    workflowName: 'Lead Intake', workflowDeleted: false, tags: ['kunde:pf'], messageAt: null,
    summary: summary({ added: ['Remove Duplicates'] }), aiTitle: null, aiDetails: [],
  };
  const md = renderChangelogMarkdown(
    {
      entries: [
        { ...base, versionId: 2, versionNumber: 14, message: 'Dedupe leads\n\nThe form fires twice.', messageSource: 'agent:Codex' },
        { ...base, versionId: 1, versionNumber: 13, message: null, messageSource: null, aiTitle: 'Slack added', aiDetails: ['Posts to #ops'] },
      ],
    },
    { title: 'Changelog – Prozess Fabrik' },
  );
  assert.equal(
    md,
    [
      '# Changelog – Prozess Fabrik',
      '',
      '## 2026-12-03 · Lead Intake: Dedupe leads',
      'v13 → v14 · Prozess Fabrik · agent:Codex',
      '',
      'The form fires twice.',
      '',
      'Was: „Remove Duplicates“ hinzugefügt',
      '',
      '## 2026-12-03 · Lead Intake: Slack added',
      'v12 → v13 · Prozess Fabrik',
      '',
      'Warum: offen',
      '',
      'Was: „Remove Duplicates“ hinzugefügt',
      '- Posts to #ops',
      '',
    ].join('\n'),
  );
  assert.match(renderChangelogMarkdown({ entries: [] }, { lang: 'en' }), /No changes yet/);
});
