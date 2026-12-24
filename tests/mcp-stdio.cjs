'use strict';
const { createProbe } = require('./mcp-probe.cjs');

const { createInterface } = require('node:readline');
const probe = createProbe({ data: { notes: [{ id: 'one', title: 'Mock note', text: 'Synthetic', scope: 'general' }] } });
const token = probe.issue('stdio-synthetic-client', 'general', ['read'], 10000);
createInterface({ input: process.stdin }).on('line', line => {
  const response = probe.handle(JSON.parse(line), token);
  if (response) process.stdout.write(JSON.stringify(response) + '\n');
});