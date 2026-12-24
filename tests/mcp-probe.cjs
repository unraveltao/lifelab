'use strict';
const { randomUUID } = require('node:crypto');

const readScopes = ['general', 'mental', 'medical'];
const toolTargets = {
  list_folders: 'folders',
  search_notes: 'notes',
  query_records: 'records',
  get_experiment: 'experiments',
};
const draftKinds = {
  draft_note: 'note',
  draft_record: 'record',
  draft_task: 'task',
  draft_plan: 'plan',
};
const scopeProperties = { scope: { type: 'string', enum: readScopes } };
const tools = [
  ...Object.keys(toolTargets).map(name => ({
    name,
    description: 'Read synthetic LifeLab ' + toolTargets[name] + ' within one authorized scope.',
    inputSchema: {
      type: 'object',
      properties: {
        ...scopeProperties,
        ...(name === 'get_experiment' ? { id: { type: 'string' } } : {}),
        ...(name === 'search_notes' ? { query: { type: 'string' } } : {}),
      },
      required: name === 'get_experiment' ? ['scope', 'id'] : ['scope'],
      additionalProperties: false,
    },
    annotations: { readOnlyHint: true, openWorldHint: false },
  })),
  ...Object.keys(draftKinds).map(name => ({
    name,
    description: 'Queue a synthetic LifeLab draft for local review.',
    inputSchema: {
      type: 'object',
      properties: {
        ...scopeProperties,
        requestId: { type: 'string', minLength: 1, maxLength: 128 },
        text: { type: 'string', minLength: 1, maxLength: 3000 },
      },
      required: ['scope', 'requestId', 'text'],
      additionalProperties: false,
    },
    annotations: { readOnlyHint: false, destructiveHint: false, idempotentHint: true, openWorldHint: false },
  })),
];

function createProbe({ data, now = Date.now, write = () => {}, online = () => true }) {
  const grants = new Map();
  const drafts = new Map();
  const inFlight = new Set();

  function issue(principal, scope, actions, ttl) {
    if (typeof principal !== 'string' || !principal || !readScopes.includes(scope) ||
        !Array.isArray(actions) || !actions.length ||
        actions.some(action => !['read', 'draft'].includes(action)) ||
        !Number.isSafeInteger(ttl) || ttl < 1 || ttl > 3600000) {
      throw new Error('Invalid grant');
    }
    const token = randomUUID();
    grants.set(token, { principal, scope, actions: new Set(actions), expires: now() + ttl });
    return token;
  }

  function authorize(token, scope, action) {
    const grant = grants.get(token);
    if (!grant || grant.expires <= now() || scope !== grant.scope || !grant.actions.has(action)) {
      throw new Error('Access denied');
    }
    return grant.principal;
  }

  function call(name, args, token) {
    const tool = tools.find(candidate => candidate.name === name);
    if (!tool || !args || Array.isArray(args) || typeof args !== 'object') throw new Error('Invalid tool or arguments');
    const { properties, required } = tool.inputSchema;
    if (Object.keys(args).some(key => !Object.hasOwn(properties, key) || typeof args[key] !== 'string') ||
        required.some(key => typeof args[key] !== 'string') ||
        !readScopes.includes(args.scope)) throw new Error('Invalid arguments');
    const { scope, requestId, id, text, query } = args;
    const principal = authorize(token, scope, tool.annotations.readOnlyHint ? 'read' : 'draft');

    if (tool.annotations.readOnlyHint) {
      const records = data[toolTargets[name]] ?? [];
      return records.filter(row => row.scope === scope)
        .filter(row => name !== 'get_experiment' || row.id === id)
        .filter(row => name !== 'search_notes' || !query ||
          [row.title, row.text, ...Object.values(row.properties ?? {})].some(value =>
            String(value ?? '').toLowerCase().includes(query.toLowerCase())))
        .map(({ id: rowId, title, text: body, properties: values }) =>
          structuredClone({ id: rowId, title, text: body, properties: values }));
    }

    if (!requestId.trim() || requestId.length > 128 || !text.trim() || text.length > 3000) {
      throw new Error('Invalid draft');
    }
    const key = JSON.stringify([principal, requestId]);
    const kind = draftKinds[name];
    const existing = drafts.get(key);
    if (existing) {
      if (existing.scope !== scope || existing.kind !== kind || existing.text !== text) {
        throw new Error('Conflicting request ID');
      }
      return { draftId: existing.id, status: existing.status };
    }
    const draft = { id: randomUUID(), scope, kind, text, token, status: 'pending' };
    drafts.set(key, draft);
    return { draftId: draft.id, status: draft.status };
  }

  async function review(id, approve) {
    const draft = [...drafts.values()].find(candidate => candidate.id === id);
    if (!draft) throw new Error('Unknown draft');
    if (draft.status !== 'pending') return draft.status;
    if (inFlight.has(id)) throw new Error('Draft save already running');
    if (approve === false) {
      draft.status = 'rejected';
      return draft.status;
    }
    if (approve !== true) throw new Error('Explicit approval required');
    authorize(draft.token, draft.scope, 'draft');
    inFlight.add(id);
    try {
      await write({ id, scope: draft.scope, kind: draft.kind, text: draft.text, source: 'ai_suggestion' });
      draft.status = 'saved';
      return draft.status;
    } finally {
      inFlight.delete(id);
    }
  }

  function handle(message, token) {
    const id = message?.id ?? null;
    const respond = data => ({ jsonrpc: '2.0', id, ...data });
    if (!message || message.jsonrpc !== '2.0' || typeof message.method !== 'string') {
      return respond({ error: { code: -32600, message: 'Invalid request' } });
    }
    if (!Object.hasOwn(message, 'id')) return undefined;
    if (!online()) return respond({ error: { code: -32000, message: 'Offline' } });
    switch (message.method) {
      case 'initialize':
        return respond({ result: { protocolVersion: '2025-06-18', serverInfo: { name: 'lifelab-synthetic-probe', version: '0.1.0' }, capabilities: { tools: {} } } });
      case 'tools/list':
        return respond({ result: { tools: structuredClone(tools) } });
      case 'tools/call':
        try {
          const value = call(message.params?.name, message.params?.arguments, token);
          return respond({ result: { content: [{ type: 'text', text: JSON.stringify(value) }] } });
        } catch (error) {
          return respond({ result: { isError: true, content: [{ type: 'text', text: error.message }] } });
        }
      default:
        return respond({ error: { code: -32601, message: 'Unknown method' } });
    }
  }

  return { issue, revoke: token => grants.delete(token), review, handle };
}

module.exports = { createProbe };
