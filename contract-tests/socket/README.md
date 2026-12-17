# Socket.IO `/app` parity harness

Replays the **same event sequence** from [`SOCKET_PARITY.md`](../../SOCKET_PARITY.md)
against the Node and Java `/app` namespaces, captures every event received (via
`onAny`), normalizes ids / timestamps / tokens, and deep-diffs the two streams. Any
behavioural difference exits non-zero — this is the gate for enabling
`SOCKET_ENABLED=true` on Java.

Unlike the REST harness one level up (which has **no** npm deps), this needs
`socket.io-client`, so it has its own `package.json`. Install once:

```bash
cd contract-tests/socket
npm install
```

## How it works

1. Opens a **user** socket (`USER_JWT`) and, if provided, a **consultant** socket
   (`CONS_JWT`) to `/app`, authenticating with `handshake.auth.token` (same JWT secret
   as REST — see `realtime/SocketHandshakeAuthenticator` on the Java side).
2. Replays the sequence from `SOCKET_PARITY.md`:
   `test_event` (probe) → `user_join_waitlist` → `accept_call` → `end_call`.
3. Captures every received event + every ack, **normalizes** (reuses the REST
   harness `../normalize.js`, plus a socket scrubber that replaces 24-hex ObjectIds,
   JWTs, ISO/epoch timestamps, `roomId`, `socketId`, `remainingTime`, `elapsedTime`,
   … with stable placeholders), stable-sorts by event name, then **deep-diffs**
   (reuses `../diff.js`).

## Safety / write gating

`user_join_waitlist`, `accept_call` and `end_call` run the **real call engine and
settlement** — they are writes. By default they are **skipped**; only the
non-mutating `test_event` echo probe + the connect/auth handshake run. To replay the
full gate sequence (TEST env only, never production):

```bash
RUN_WRITES=1 node app-parity.js
```

This mirrors the write-gating on the REST fixtures (`"write": true`, run only with
`RUN_WRITES=1`).

## Usage

```bash
# Node baseline only (no Java diff) — safe anywhere:
NODE_URL=http://localhost:8000 USER_JWT=<test-user-token> node app-parity.js

# Full parity once Java has SOCKET_ENABLED=true:
NODE_URL=http://localhost:8000 JAVA_URL=http://localhost:8082 \
  USER_JWT=<test-user-token> CONS_JWT=<test-consultant-token> \
  CONSULTANT_ID=<id> ROOM_ID=<room> WAITLIST_ID=<id> \
  RUN_WRITES=1 node app-parity.js
```

### Environment variables

| Var | Required | Meaning |
|---|---|---|
| `NODE_URL` | yes | Node base URL incl. port (socket.io on the Node HTTP port, default `:8000`). |
| `JAVA_URL` | no | Java netty-socketio base URL (`SOCKET_PORT`, default `:8082`). Omit = Node baseline only. |
| `USER_JWT` | yes | Test **user** JWT for the handshake. |
| `CONS_JWT` | no | Test **consultant** JWT; required for the `accept_call` step. |
| `CONSULTANT_ID`, `ROOM_ID`, `WAITLIST_ID` | no | Ids for the gate sequence payloads. |
| `RUN_WRITES=1` | no | Replay the mutating call-engine gate sequence (TEST only). |
| `SOCKET_CONNECT_TIMEOUT_MS`, `SOCKET_SETTLE_MS` | no | Tune connect timeout / settle window. |

## Exit codes

- `0` — parity clean, **or** Node baseline captured with no `JAVA_URL`, **or** Java
  socket unavailable (`SOCKET_ENABLED=false`) so parity simply stays unverified.
- `1` — both servers up and the event streams differ (prints the field paths).
- `2` — `socket.io-client` missing, `NODE_URL` unset, or the Node socket is down
  (Node is the source of truth, so that is fatal).

## Status

**NOT-RECORDED / UNVERIFIED on this machine.** There is no running TEST Node +
Mongo/Redis + valid tokens here, and Java keeps `SOCKET_ENABLED=false`, so this script
is deliverable-only until a human runs it on TEST. Nothing here enables any flag.
