import assert from 'node:assert/strict';
import { once } from 'node:events';
import { test } from 'node:test';
import { createBridge } from './index.mjs';

const token = 'NEXO_ONLY_TEST_DO_NOT_DEPLOY_ABCDEF';
const tool = 'dsh_modsearch_read_page';
async function setup(t, tools, deadline) {
  const { server, stop } = createBridge(tools, token, deadline);
  t.after(stop);
  server.listen(0, '127.0.0.1');
  await once(server, 'listening');
  return (method, params, { credential = token, signal } = {}) => fetch(`http://127.0.0.1:${server.address().port}/mcp`, {
    method: 'POST', headers: { 'content-type': 'application/json', authorization: `Bearer ${credential}` }, signal,
    body: JSON.stringify({ jsonrpc: '2.0', id: 'r', method, params }),
  });
}

test('authenticated discovery, original DSH batch execution, structured output and policy rejection', async (t) => {
  let enabled = true;
  let allowed = true;
  let runs = 0;
  const call = await setup(t, { get: (n) => n === 'read_page' && enabled,
    execute: async ({ calls, signal, agent }) => {
      assert.equal(agent, undefined);
      assert.equal(signal.aborted, false);
      const [c] = calls;
      assert.equal(c.name, 'read_page');
      assert.deepEqual(JSON.parse(c.arguments), { url: 'https://example.org/', query: 'title' });
      if (!allowed) return { results: [{ result: { isError: true } }] };
      runs++;
      return { results: [{ result: { isError: false, value: { summary: 'test evidence', links: ['https://example.org/'] } } }] };
    },
  });
  const invoke = () => call('tools/call', { name: tool, arguments: { url: 'https://example.org', query: 'title' } });
  assert.equal((await call('tools/list', {}, { credential: 'wrong' })).status, 403);
  assert.equal((await (await call('initialize', { protocolVersion: '2025-06-18' })).json()).result.serverInfo.version, '0.1.0');
  assert.equal((await (await call('tools/list')).json()).result.tools[0].name, tool);
  assert.ok((await (await call('tools/call', { name: 'shell', arguments: {} })).json()).error);
  assert.ok((await (await call('tools/call', { name: tool, arguments: { url: 'https://example.org', sessionId: 'forged' } })).json()).error);
  assert.equal((await (await invoke()).json()).result.structuredContent.summary, 'test evidence');
  allowed = false;
  assert.equal((await (await invoke()).json()).result.isError, true);
  enabled = false;
  assert.deepEqual((await (await call('tools/list')).json()).result.tools, []);
  assert.equal((await (await invoke()).json()).result.isError, true);
  assert.equal(runs, 1);
});

test('disconnect and deadlines are propagated through the DSH execution signal', async (t) => {
  let start;
  let aborted;
  const running = new Promise((resolve) => { start = resolve; });
  const stopped = new Promise((resolve) => { aborted = resolve; });
  const call = await setup(t, { get: () => true, execute: ({ signal }) => {
    start();
    return once(signal, 'abort').then(() => { aborted(); return { results: [] }; });
  } }, 300);
  const controller = new AbortController();
  const args = { name: tool, arguments: { url: 'https://example.org' } };
  const request = call('tools/call', args, { signal: controller.signal });
  const rejected = assert.rejects(request, { name: 'AbortError' });
  await running;
  controller.abort();
  await rejected;
  await stopped;
  assert.equal((await (await call('tools/call', args)).json()).result.isError, true);
});
