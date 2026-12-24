
const assert = require('node:assert/strict');
const { test } = require('node:test');
const { createProbe } = require('./mcp-probe.cjs');
function fixture() {
  let now = 1000;
  let online = true;
  let fail = false;
  const committed = new Map();
  const probe = createProbe({
    data: {
      folders: [{ id: 'f1', title: 'Synthetic Wellness', scope: 'general' }, { id: 'f2', title: 'Renamed folder', scope: 'medical' }],
      notes: [{ id: 'n1', title: 'Walk', text: 'Synthetic walk', properties: { distance: '2 km' }, attachments: ['private'], scope: 'general' },
        { id: 'n2', title: 'Synthetic checkup', scope: 'medical', attachments: ['private'] },
        { id: 'n3', title: 'Synthetic reflection', scope: 'mental' }],
      records: [{ id: 'r1', title: 'Synthetic record', scope: 'general' }],
      experiments: [{ id: 'e1', title: 'Synthetic experiment', scope: 'general' }]
    },
    now: () => now,
    online: () => online,
    write(entry) {
      if (fail) throw new Error('Synthetic save failure');
      committed.set(entry.id, entry);
    }
  });
  const transcript = (method, params, token) => probe.handle({ jsonrpc: '2.0', id: 1, method, params }, token);
  const call = (name, args, token) => {
    const result = transcript('tools/call', { name, arguments: args }, token).result;
    return result.isError ? result.content[0].text : JSON.parse(result.content[0].text);
  };
  return { probe, call, transcript, committed, setNow: value => { now = value; },
    offline: () => { online = false; }, fail: value => { fail = value; } };
}
test('discovers eight tools and rejects remote review', () => {
  const { transcript } = fixture();
  assert.equal(transcript('initialize').result.capabilities.tools.constructor, Object);
  assert.equal(transcript('tools/list').result.tools.length, 8);
  assert.equal(transcript('review').error.code, -32601);
});
test('queries notes, typed attributes, records and an experiment without exposing attachments', () => {
  const { probe, call } = fixture();
  const grant = probe.issue('synthetic-client', 'general', ['read'], 500);
  const result = call('search_notes', { scope: 'general', query: '2 KM' }, grant);
  assert.deepEqual(result, [{ id: 'n1', title: 'Walk', text: 'Synthetic walk', properties: { distance: '2 km' } }]);
  assert.equal(call('query_records', { scope: 'general' }, grant)[0].id, 'r1');
  assert.equal(call('get_experiment', { scope: 'general', id: 'e1' }, grant)[0].id, 'e1');
  assert.equal(call('list_folders', { scope: 'general' }, grant).length, 1);
});
test('medical and mental permissions are independent, and folder rename does not grant access', () => {
  const { probe, call } = fixture();
  const grant = probe.issue('synthetic-client', 'medical', ['read'], 500);
  assert.equal(call('search_notes', { scope: 'mental' }, grant), 'Access denied');
  assert.equal(call('list_folders', { scope: 'general' }, grant), 'Access denied');
  assert.equal(call('list_folders', { scope: 'medical' }, grant)[0].title, 'Renamed folder');
  const other = probe.issue('synthetic-client', 'mental', ['read'], 500);
  assert.deepEqual(call('search_notes', { scope: 'mental' }, other), [{ id: 'n3', title: 'Synthetic reflection' }]);
});
test('drafts remain local-review only, persist once in the fixture, and acknowledge retry', async () => {
  const { probe, call, committed } = fixture();
  const grant = probe.issue('synthetic-client', 'general', ['draft'], 500);
  const payload = { scope: 'general', requestId: 'client-1', text: 'Synthetic draft' };
  const draft = call('draft_record', payload, grant);
  assert.equal(committed.size, 0);
  assert.equal(draft.status, 'pending');
  assert.deepEqual(call('draft_record', payload, grant), draft);
  assert.equal(call('draft_task', payload, grant), 'Conflicting request ID');
  assert.equal(await probe.review(draft.draftId, true), 'saved');
  assert.equal(await probe.review(draft.draftId, true), 'saved');
  assert.equal(committed.size, 1);
  assert.equal(committed.get(draft.draftId).source, 'ai_suggestion');
  assert.equal(call('draft_record', payload, grant).status, 'saved');
});
test('denies expired or revoked grants, including pending sensitive writes', async () => {
  const { probe, call, setNow, committed } = fixture();
  const expired = probe.issue('synthetic-client', 'mental', ['read'], 10);
  setNow(1010);
  assert.equal(call('search_notes', { scope: 'mental' }, expired), 'Access denied');
  const grant = probe.issue('synthetic-client', 'medical', ['draft'], 500);
  const draft = call('draft_note', { scope: 'medical', requestId: 'second', text: 'Synthetic note' }, grant);
  probe.revoke(grant);
  await assert.rejects(probe.review(draft.draftId, true), /Access denied/);
  assert.equal(committed.size, 0);
});
test('offline remote calls fail while local review works; save failures remain retryable', async () => {
  const { probe, call, transcript, committed, offline, fail } = fixture();
  const grant = probe.issue('synthetic-client', 'general', ['draft'], 500);
  const draft = call('draft_plan', { scope: 'general', requestId: 'third', text: 'Synthetic plan' }, grant);
  offline();
  assert.equal(transcript('tools/list').error.message, 'Offline');
  fail(true);
  await assert.rejects(probe.review(draft.draftId, true), /Synthetic save failure/);
  assert.equal(committed.size, 0);
  fail(false);
  assert.equal(await probe.review(draft.draftId, true), 'saved');
  assert.equal(committed.size, 1);
});
