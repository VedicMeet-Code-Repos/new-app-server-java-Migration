'use strict';

/**
 * Socket.IO /app namespace parity harness (PROMPT 11).
 *
 * Replays the SAME event sequence from SOCKET_PARITY.md against the Node and the
 * Java `/app` namespaces, captures every received event with `onAny`, normalizes
 * ids / timestamps / tokens, and deep-diffs the two event streams. Any behavioural
 * difference exits non-zero so this can gate enabling SOCKET_ENABLED on Java.
 *
 * Node socket.io runs on the Node HTTP port (default 8000). Java uses
 * netty-socketio (com.corundumstudio.socketio) on SOCKET_PORT (default 8082) and is
 * gated OFF by SOCKET_ENABLED=false — so when Java's socket server is down this
 * script REPORTS "java socket unavailable" and does NOT crash (parity simply stays
 * unverified, exactly like the NOT-RECORDED REST fixtures).
 *
 * Auth: socket.handshake.auth.token = JWT (same secret as REST). User token joins
 * the waitlist and ends the call; consultant token accepts it.
 *
 *   NODE_URL=http://localhost:8000 JAVA_URL=http://localhost:8082 \
 *   USER_JWT=<test-user-token> CONS_JWT=<test-consultant-token> \
 *   CONSULTANT_ID=<id> ROOM_ID=<room> WAITLIST_ID=<id> \
 *   node app-parity.js
 *
 * By default only the NON-mutating handshake + `test_event` echo probe runs (safe on
 * any environment). The full user_join_waitlist -> accept_call -> end_call gate
 * sequence runs the real call engine + settlement, so it is a WRITE and only fires
 * when RUN_WRITES=1 is set (mirrors the write-gated REST fixtures). Never run the
 * write sequence against production.
 */

const { normalize } = require('../normalize');
const { deepDiff } = require('../diff');

let io;
try {
  io = require('socket.io-client');
  // socket.io-client v4 exports { io }; v2/v3 export the function directly.
  if (io && typeof io.io === 'function') io = io.io;
} catch (e) {
  console.error('socket.io-client is not installed. Run `npm install` in contract-tests/socket/ first.');
  process.exit(2);
}

const NAMESPACE = '/app';
const CONNECT_TIMEOUT_MS = Number(process.env.SOCKET_CONNECT_TIMEOUT_MS || 6000);
const SETTLE_MS = Number(process.env.SOCKET_SETTLE_MS || 1500);
const RUN_WRITES = process.env.RUN_WRITES === '1';

const env = (name, fallback) => process.env[name] || fallback;

/**
 * The parity sequence, mirrored from SOCKET_PARITY.md. `write:true` steps run the
 * call engine / settlement and only fire under RUN_WRITES=1. `actor` picks which
 * authenticated socket emits. `ack:true` captures the acknowledgement payload too.
 */
function buildSequence() {
  const consultantId = env('CONSULTANT_ID', '000000000000000000000000');
  const roomId = env('ROOM_ID', 'parity-room');
  const waitlistId = env('WAITLIST_ID', '000000000000000000000001');
  return [
    // Non-mutating warm-up probe — always safe to run.
    { name: 'test_event', actor: 'user', payload: { ping: 'parity' }, ack: true, write: false },
    // The gate sequence (SOCKET_PARITY.md "user join, consultant accept, call end").
    { name: 'user_join_waitlist', actor: 'user', payload: { consultantId, roomId }, ack: true, write: true },
    { name: 'accept_call', actor: 'cons', payload: { roomId, type: 'chat' }, ack: false, write: true },
    { name: 'end_call', actor: 'user', payload: { waitlistId, elapsedTime: 60 }, ack: true, write: true },
  ];
}

/** 24-hex ObjectId. */
const OBJECT_ID = /^[a-f0-9]{24}$/i;
/** JWT (three base64url segments). */
const JWT_RE = /^[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+$/;
/** ISO-8601 timestamp. */
const ISO_RE = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}/;

/** Keys whose VALUES are clock/id/token volatile regardless of shape. */
const VOLATILE_KEYS = new Set([
  'roomId', 'room', 'socketId', 'callId', 'token', 'jwt',
  'timestamp', 'time', 'createdAt', 'updatedAt', 'startTime', 'endTime',
  'remainingTime', 'elapsedTime', 'expiresAt', 'serverTime', 'ts',
]);

/** Replace volatile scalars so only REAL behavioural differences survive the diff. */
function scrub(value, key) {
  if (VOLATILE_KEYS.has(key)) return `<${key}>`;
  if (typeof value === 'string') {
    if (OBJECT_ID.test(value)) return '<id>';
    if (JWT_RE.test(value) && value.length > 40) return '<token>';
    if (ISO_RE.test(value)) return '<ts>';
    return value;
  }
  if (typeof value === 'number') {
    // 13-digit epoch ms or 10-digit epoch s -> volatile.
    if (value > 1_000_000_000 && Number.isInteger(value)) return '<epoch>';
    return value;
  }
  if (Array.isArray(value)) return value.map((v) => scrub(v, '[]'));
  if (value && typeof value === 'object') {
    const out = {};
    for (const [k, v] of Object.entries(value)) out[k] = scrub(v, k);
    return out;
  }
  return value;
}

/** Normalize one captured event: strip global volatile keys then scrub scalars. */
function normalizeEvent(entry) {
  return {
    event: entry.event,
    payload: scrub(normalize(entry.payload), '<root>'),
  };
}

/** Stable order so socket timing jitter never shows up as a false diff. */
function orderEvents(events) {
  return events
    .map(normalizeEvent)
    .sort((a, b) => (a.event < b.event ? -1 : a.event > b.event ? 1 : 0));
}

function connect(url, token) {
  return new Promise((resolve) => {
    const socket = io(url.replace(/\/$/, '') + NAMESPACE, {
      transports: ['websocket'],
      forceNew: true,
      reconnection: false,
      timeout: CONNECT_TIMEOUT_MS,
      auth: { token },
      // socket.io v2 fallback: some servers read the token from query.
      query: { token },
    });
    const received = [];
    socket.onAny((event, ...args) => {
      received.push({ event, payload: args.length <= 1 ? args[0] : args });
    });
    const timer = setTimeout(() => {
      socket.close();
      resolve({ ok: false, reason: `connect timeout after ${CONNECT_TIMEOUT_MS}ms`, socket: null, received });
    }, CONNECT_TIMEOUT_MS);
    socket.on('connect', () => {
      clearTimeout(timer);
      resolve({ ok: true, socket, received });
    });
    socket.on('connect_error', (err) => {
      clearTimeout(timer);
      socket.close();
      resolve({ ok: false, reason: `connect_error: ${err && err.message ? err.message : err}`, socket: null, received });
    });
  });
}

function emitStep(socket, step) {
  return new Promise((resolve) => {
    if (!step.ack) { socket.emit(step.name, step.payload); return resolve(undefined); }
    let done = false;
    const t = setTimeout(() => { if (!done) { done = true; resolve({ __ackTimeout: true }); } }, SETTLE_MS);
    socket.emit(step.name, step.payload, (ack) => {
      if (done) return;
      done = true; clearTimeout(t); resolve(ack);
    });
  });
}

async function runSequence(sockets, received) {
  const sequence = buildSequence();
  for (const step of sequence) {
    if (step.write && !RUN_WRITES) {
      console.log(`  write-skip  ${step.name} (set RUN_WRITES=1 to replay the call-engine gate)`);
      continue;
    }
    const socket = sockets[step.actor];
    if (!socket) continue;
    const ack = await emitStep(socket, step);
    if (ack !== undefined) received.push({ event: `ack:${step.name}`, payload: ack });
    await new Promise((r) => setTimeout(r, 250));
  }
  // Let any server-pushed events (call_status_update, app_action, ...) arrive.
  await new Promise((r) => setTimeout(r, SETTLE_MS));
}

/** Connect user+consultant to one server, replay the sequence, return captured events. */
async function captureFrom(url, label) {
  const userToken = env('USER_JWT', '');
  const consToken = env('CONS_JWT', '');
  const user = await connect(url, userToken);
  if (!user.ok) return { unavailable: true, reason: user.reason };

  // The consultant socket is optional: without CONS_JWT only the user-side (test_event)
  // probe runs. accept_call is skipped if no consultant socket connected.
  let cons = { ok: false, socket: null, received: [] };
  if (consToken) {
    cons = await connect(url, consToken);
    if (!cons.ok) console.log(`  note: ${label} consultant socket not connected (${cons.reason})`);
  }

  const emitted = [];
  await runSequence({ user: user.socket, cons: cons.socket }, emitted);

  const all = [...user.received, ...(cons.received || []), ...emitted];
  user.socket.close();
  if (cons.socket) cons.socket.close();
  return { unavailable: false, events: all };
}

async function main() {
  const nodeUrl = env('NODE_URL', '');
  const javaUrl = env('JAVA_URL', '');
  if (!nodeUrl) {
    console.error('Set NODE_URL (and optionally JAVA_URL) to run socket parity.');
    process.exit(2);
  }

  console.log(`node   <- ${nodeUrl}${NAMESPACE}`);
  const node = await captureFrom(nodeUrl, 'node');
  if (node.unavailable) {
    console.error(`FATAL node socket unavailable: ${node.reason}`);
    console.error('Node is the source of truth; cannot verify parity without it.');
    process.exit(2);
  }

  if (!javaUrl) {
    console.log('\nJAVA_URL not set — captured Node baseline only (parity NOT verified).');
    console.log(`Captured ${node.events.length} Node events:`);
    orderEvents(node.events).forEach((e) => console.log(`  - ${e.event}`));
    console.log('\nSet JAVA_URL (Java with SOCKET_ENABLED=true) to diff.');
    process.exit(0);
  }

  console.log(`java   <- ${javaUrl}${NAMESPACE}`);
  const java = await captureFrom(javaUrl, 'java');
  if (java.unavailable) {
    console.log(`\njava socket unavailable: ${java.reason}`);
    console.log('Expected while SOCKET_ENABLED=false — parity stays UNVERIFIED (not a failure here).');
    console.log(`Node baseline captured ${node.events.length} events.`);
    process.exit(0);
  }

  const nodeEvents = orderEvents(node.events);
  const javaEvents = orderEvents(java.events);
  const diffs = deepDiff(nodeEvents, javaEvents);

  console.log(`\nnode events: ${nodeEvents.length}   java events: ${javaEvents.length}`);
  if (diffs.length === 0) {
    console.log('PASS  /app socket parity clean (ids/timestamps/tokens normalized).');
    process.exit(0);
  }
  console.log('FAIL  /app socket parity differences:');
  diffs.slice(0, 60).forEach((d) => console.log(`   - ${d}`));
  if (diffs.length > 60) console.log(`   ...and ${diffs.length - 60} more`);
  process.exit(1);
}

main().catch((e) => {
  console.error(`socket parity crashed: ${e && e.stack ? e.stack : e}`);
  process.exit(2);
});
