import { createServer } from 'node:http';
import { randomUUID, timingSafeEqual } from 'node:crypto';

export const name = 'nexo-tool-bridge';
export const inject = ['tools'];
const versions = new Set(['2025-06-18', '2025-03-26']);
const toolName = 'dsh_modsearch_read_page';
const dshName = 'read_page';
const schema = {
  type: 'object', additionalProperties: false, required: ['url'],
  properties: { url: { type: 'string', maxLength: 2048 }, query: { type: 'string', maxLength: 512 } },
};
const info = {
  name: toolName, title: 'DSH · ModSearch 网页阅读',
  description: 'Read a public web page using the original ModSearch tool in the configured DSH host. Returns structured page evidence. The URL is sent to that host.',
  inputSchema: schema, annotations: { readOnlyHint: true, destructiveHint: false, idempotentHint: true, openWorldHint: true },
};

function decodeArgs(value) {
  if (!value || typeof value !== 'object' || Array.isArray(value) ||
      Object.keys(value).some((key) => key !== 'url' && key !== 'query') ||
      typeof value.url !== 'string' || value.url.length > 2048 ||
      (value.query !== undefined && (typeof value.query !== 'string' || value.query.length > 512))) return null;
  let url;
  try { url = new URL(value.url); } catch { return null; }
  if (!['https:', 'http:'].includes(url.protocol) || url.username || url.password) return null;
  // ModSearch owns the fetch and enforces its own public-network constraints.
  return { url: url.href, ...(value.query === undefined ? {} : { query: value.query }) };
}

export function createBridge(tools, token, deadlineMs = 28000) {
  if (!/^[A-Za-z0-9_-]{32,128}$/.test(token)) throw new Error('Set a dedicated NEXO_DSH_MCP_TOKEN (32–128 base64url chars).');
  const expected = Buffer.from(`Bearer ${token}`);
  let pending = 0;
  const active = new Set();
  const server = createServer(async (req, res) => {
    const send = (code, value) => {
      if (res.destroyed || res.writableEnded) return;
      if (value === undefined) { res.writeHead(code).end(); return; }
      res.writeHead(code, { 'content-type': 'application/json; charset=utf-8', 'cache-control': 'no-store' }).end(JSON.stringify(value));
    };
    // Bind to loopback and require auth even behind a reverse proxy. No browser origins.
    const auth = Buffer.from(req.headers.authorization ?? '');
    if (req.headers.origin || auth.length !== expected.length || !timingSafeEqual(auth, expected)) return send(403);
    if (req.url !== '/mcp') return send(404);
    if (req.method !== 'POST') { res.setHeader('Allow', 'POST'); return send(405); }
    if (!/^application\/json(?:;|$)/i.test(req.headers['content-type'] ?? '')) return send(415);
    let body;
    try {
      const chunks = [];
      let bytes = 0;
      for await (const chunk of req) {
        bytes += chunk.length;
        if (bytes > 16384) return send(413);
        chunks.push(chunk);
      }
      body = JSON.parse(Buffer.concat(chunks).toString('utf8'));
    } catch { return send(400, { jsonrpc: '2.0', id: null, error: { code: -32700, message: 'INVALID_JSON' } }); }
    const id = body?.id;
    const ok = (result) => send(200, { jsonrpc: '2.0', id, result });
    const fail = (code, message) => send(200, { jsonrpc: '2.0', id: id ?? null, error: { code, message } });
    if (body?.jsonrpc !== '2.0' || typeof body.method !== 'string' ||
        (id !== undefined && typeof id !== 'string' && !Number.isSafeInteger(id))) return fail(-32600, 'INVALID_REQUEST');
    if (id === undefined) return send(202);
    switch (body.method) {
      case 'initialize': return ok({ protocolVersion: versions.has(body.params?.protocolVersion) ? body.params.protocolVersion : '2025-06-18',
        capabilities: { tools: {} }, serverInfo: { name: 'Nexo · DSH ModSearch', version: '0.1.0' } });
      case 'ping': return ok({});
      case 'tools/list': return ok({ tools: tools.get(dshName) ? [info] : [] });
      case 'tools/call': break;
      default: return fail(-32601, 'METHOD_NOT_EXPORTED');
    }
    const args = decodeArgs(body.params?.arguments);
    if (body.params?.name !== toolName || !args) return fail(-32602, 'UNSUPPORTED_TOOL_OR_ARGUMENTS');
    const toolError = (code) => ok({ isError: true, content: [{ type: 'text', text: code }] });
    if (!tools.get(dshName)) return toolError('DSH_TOOL_UNAVAILABLE');
    if (pending >= 2) return toolError('DSH_TOOL_BUSY');
    pending++;
    const controller = new AbortController();
    active.add(controller);
    const abort = () => controller.abort();
    res.on('close', abort);
    const timeout = setTimeout(abort, deadlineMs);
    const replyTimeout = setTimeout(() => toolError('DSH_TOOL_TIMEOUT'), deadlineMs);
    try {
      // Never call ToolDefinition.execute directly. DSH validates and applies its normal policy.
      // This v1 bridge exports only a stateless tool and accepts no remote session/scope identifier.
      const batch = await tools.execute({ calls: [{ type: 'tool-call', id: randomUUID(), name: dshName, arguments: JSON.stringify(args) }],
        signal: controller.signal, maxParallelToolCalls: 1 });
      if (controller.signal.aborted) return toolError('DSH_TOOL_CANCELLED_OR_TIMED_OUT');
      const result = batch.results[0]?.result;
      if (!result || result.isError !== false || !result.value || typeof result.value !== 'object' || Array.isArray(result.value)) {
        return toolError('DSH_TOOL_FAILED_OR_DENIED');
      }
      const serialized = JSON.stringify(result.value);
      if (Buffer.byteLength(serialized) > 96 * 1024) return toolError('DSH_TOOL_RESULT_TOO_LARGE');
      return ok({ isError: false, structuredContent: result.value, content: [{ type: 'text', text: serialized }] });
    } catch { return toolError('DSH_EXECUTOR_UNAVAILABLE_OR_FAILED'); }
    finally {
      pending--;
      active.delete(controller);
      clearTimeout(timeout);
      clearTimeout(replyTimeout);
      res.off('close', abort);
    }
  });
  server.requestTimeout = 12000;
  server.headersTimeout = 8000;
  return { server, stop() {
    for (const controller of active) controller.abort();
    server.close();
    server.closeAllConnections();
  } };
}

export function apply(ctx, config = {}) {
  const port = config.port ?? 17342;
  if (!Number.isInteger(port) || port < 1024 || port > 65535) throw new Error('Invalid DSH bridge port.');
  ctx.effect(() => {
    const bridge = createBridge(ctx.tools, process.env.NEXO_DSH_MCP_TOKEN ?? '');
    bridge.server.on('error', () => console.error('[nexo-tool-bridge] could not bind the configured loopback port'));
    bridge.server.listen(port, '127.0.0.1');
    return bridge.stop;
  });
}
