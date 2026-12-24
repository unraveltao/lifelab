
const { spawn } = require('node:child_process');
const assert = require('node:assert/strict');
const { test } = require('node:test');
const { createInterface } = require('node:readline');

test('JSON-RPC connects over stdio, discovers tools, and queries a synthetic note', async () => {
  const childProgram = require('node:path').join(__dirname, 'mcp-stdio.cjs');
  const child = spawn(process.execPath, [childProgram], { stdio: ['pipe', 'pipe', 'pipe'], windowsHide: true });
  const closed = new Promise((resolve, reject) => {
    child.once('error', reject);
    child.once('close', resolve);
  });
  const rows = createInterface({ input: child.stdout })[Symbol.asyncIterator]();
  const send = (id, method, params) => child.stdin.write(JSON.stringify({ jsonrpc: '2.0', id, method, params }) + '\n');
  const read = async () => JSON.parse((await rows.next()).value);
  try {
    send(1, 'initialize');
    assert.equal((await read()).result.serverInfo.name, 'lifelab-synthetic-probe');
    send(2, 'tools/list');
    assert.equal((await read()).result.tools.length, 8);
    send(3, 'tools/call', { name: 'search_notes', arguments: { scope: 'general', query: 'mock' } });
    assert.deepEqual(JSON.parse((await read()).result.content[0].text), [{ id: 'one', title: 'Mock note', text: 'Synthetic' }]);
    send(4, 'tools/call', { name: 'search_notes', arguments: { scope: 'medical' } });
    assert.equal((await read()).result.isError, true);
  } finally {
    child.stdin.end();
    assert.equal(await closed, 0);
  }
});