# Socket.IO parity (PROMPT 6 — real-time / `/app` + `/live_event`)

Audit of the Node `sockets/` tree against the Java `realtime/` package. This is the
**wire contract** the mobile user app (the `useLiveCallOps` hook) and the consultant app
speak. The goal of PROMPT 6 is parity of **event names + payloads + rooms**, not a rewrite:
every Java handler must accept/emit the exact event Node does, and the Redis bridge must let
Node and Java deliver into each other's rooms during a mixed rollout.

> **Status: AUDITED + scaffolded, NOT activated.** The Java Socket.IO server
> (`realtime/SocketIoConfig`, netty-socketio / `com.corundumstudio.socketio`) stays **OFF**.
> `SOCKET_ENABLED=false`, `SOCKET_REDIS_FANOUT_ENABLED=false`, `CALL_EXECUTION_ENABLED=false`,
> `LIVE_EVENT_EXECUTION_ENABLED=false`, `CONSULTANT_SESSION_EXECUTION_ENABLED=false`,
> `APP_SOCKET_WRITES_ENABLED=false` (all defaults in `application.yml`). Node remains the sole
> owner of sockets, call timers, and settlement until a two-phone call test and a Socket.IO
> client diff pass on TEST.

## Topology

| Concern | Node | Java (scaffold) |
|---|---|---|
| Server | `socket.io` attached to the HTTP server; namespaces registered in `sockets/index.js` | `realtime/SocketIoConfig` → `SocketIOServer` on `SOCKET_PORT` (default **8082**), gated by `SOCKET_ENABLED` |
| Namespaces | `/app` (`sockets/namespaces/app.js`), `/live_event` (`sockets/namespaces/live_event.js`) | `SocketEvents.NAMESPACE_APP` = `/app`, `SocketEvents.NAMESPACE_LIVE_EVENT` = `/live_event` |
| Handshake auth | `const { token } = socket.handshake.auth` → JWT verify (same secret as REST) | `realtime/SocketHandshakeAuthenticator` reads `handshake.auth.token`, same `JwtService` |
| Multi-instance / cross-stack delivery | `utils/socket-io-adapter-setup.js` → `io.adapter(createRedisAdapter(pubClient, subClient))` (`@socket.io/redis-adapter` 8.3.0) | `realtime/SocketRedisFanoutConfiguration` + `SocketEventPublisher` use Node's `socket:io:emit` bridge; gated by `SOCKET_REDIS_FANOUT_ENABLED` |
| Rooms | each socket joins its own `user_id` / `consultant_id` room on connect; call sockets also join `roomId`; live-event sockets join `event_id` | mirrored in `AppSocketSessionStore` / `MongoAppSocketSessionStore` + `CallSocketBackend` |
| Call engine | `utils/classes/call.js` emits `call_*` events + drives timers | `CallSocketDispatcher` / `MongoRedisCallSocketBackend` (inert until `CALL_EXECUTION_ENABLED`) |

**Rooms are keyed by raw Mongo id strings.** Node does `namespace.to(user_id.toString())`
and `namespace.to(consultant_id.toString())`; the Java session store keys rooms by the same
24-hex id so a Redis-bridged emit from either stack lands in the same room.

## `/app` namespace — client → server (incoming)

Payloads are transcribed from `app.js` `socket.on(...)` destructuring. `cb` = Socket.IO ack
callback. Java column = the `SocketEvents` constant the handler is registered under.

| Event | Payload | Ack? | Emits (server → room) | Java constant | Notes |
|---|---|---|---|---|---|
| `disconnect` | — | — | — | (lifecycle) | presence cleanup |
| `test_event` | `data` | no | `test_event` back to caller | `TEST_EVENT` | echo probe, keep for canary |
| `session_switch_permission` | `{ channel, waitlistId, type }` | yes | `listening_session_switch_permission` → `consultant_id` **and** `user_id` rooms | `SESSION_SWITCH_PERMISSION` | emits to both parties on every branch |
| `session_switch_logs` | `{ channel, waitlistId }` | no | — | `SESSION_SWITCH_LOGS` | write path (log) |
| `get_consultant_details` | `{ waitlistId }` | yes | — (ack only) | `GET_CONSULTANT_DETAILS` | read |
| `on_going_session_activity` | `{ to, type, message }` | no | `on_going_session_activity` → `to` room | `ON_GOING_SESSION_ACTIVITY` | direct relay to `to` |
| `get_last_call_mode` | `{ waitlistId, roomId, currentChannel }` | yes | `get_last_call_mode` → `consultant_id` / `user_id` | `GET_LAST_CALL_MODE` | |
| `get-session-details` | `{ waitlistId }` | yes | — | `GET_SESSION_DETAILS` | read (hyphenated name — keep) |
| `get-blocked-chats-ranges` | `{ waitlistId }` | yes | — | `GET_BLOCKED_CHATS_RANGES` | read (hyphenated name — keep) |
| `user_waitlist_status` | `()` | yes | — | `USER_WAITLIST_STATUS` | read; no payload, ack only |
| `user_cancel_session` | `{ waitlistId, status='canceled', reason, used_for }` | yes | — | `USER_CANCEL_SESSION` | **write**; default `status` = `canceled` |
| `user_join_waitlist` | `{ consultantId, roomId }` | yes | — | `USER_JOIN_WAITLIST` | **write** |
| `room_remaining_time` | `{ roomId, callStatus }` | yes | — | `ROOM_REMAINING_TIME` | Redis-clock read |
| `can_send_message` | `{ waitlistId, message }` | yes | — | `CAN_SEND_MESSAGE` | post-call message-limit check |
| `can_send_message_in_leave_for_consultant` | `{ consultantId, userId }` | yes | — | `CAN_SEND_MESSAGE_IN_LEAVE_FOR_CONSULTANT` | |
| `cancel_call` | `{ roomId, isCallSessionType }` | no | `call_error` on failure | `CANCEL_CALL` | **call engine** |
| `check_call_status` | `{ roomId }` | yes | `call_error` on failure | `CHECK_CALL_STATUS` | |
| `accept_call` | `{ roomId, type }` | no | `call_error` on failure | `ACCEPT_CALL` | **call engine** |
| `end_call` | `{ waitlistId, elapsedTime }` | yes | `call_error` on failure | `END_CALL` | **call engine + settlement** |
| `verify_end_call` | `{ roomId }` | yes | `call_error` on failure | `VERIFY_END_CALL` | |
| `extend_call` | `{ roomId, additionalSeconds }` | no | `extend_call_failed` / `call_error` | `EXTEND_CALL` | |
| `join_room` | `{ roomId }` | no | — | `JOIN_ROOM` | `socket.join(roomId)` |
| `leave_room` | `{ roomId }` | no | — | `LEAVE_ROOM` | `socket.leave(roomId)` |
| `connection_error` | `err` | — | — | (lifecycle) | namespace-level |

### `/app` namespace — server → client (outgoing)

From `app.js` emits + `utils/classes/call.js`. All mapped in `SocketEvents`.

| Event | Trigger | Java constant |
|---|---|---|
| `call_error` | any call handler failure (`{ message, ... }`) | `CALL_ERROR` |
| `call_status_update` | call.js state transitions | `CALL_STATUS_UPDATE` |
| `call_canceled` | call.js cancel | `CALL_CANCELED` |
| `call_partially_accepted` | call.js multi-consultant fan-out | `CALL_PARTIALLY_ACCEPTED` |
| `call_missed_calling_next_consultant` | call.js missed → next consultant | `CALL_MISSED_CALLING_NEXT_CONSULTANT` |
| `extend_call_failed` | `extend_call` failure | `EXTEND_CALL_FAILED` |
| `listening_session_switch_permission` | `session_switch_permission` | `LISTENING_SESSION_SWITCH_PERMISSION` |
| `on_going_session_activity` | relay | `ON_GOING_SESSION_ACTIVITY` |
| `get_last_call_mode` | relay | `GET_LAST_CALL_MODE` |
| `app_action` | call.js app-command push | `APP_ACTION` |

## `/live_event` namespace

From `sockets/namespaces/live_event.js`. Same handshake-auth + Redis adapter.

| Event (in) | Payload | Ack? | Emits | Java constant |
|---|---|---|---|---|
| `get_live_event` | `()` | yes | — | `GET_LIVE_EVENT` |
| `join_live_event` | `{ event_id }` | yes | — (joins `event_id` room) | `JOIN_LIVE_EVENT` |
| `event_consultant_action` | `params` → `{ actionType, actionValue }` | yes | `event_consultant_action` → `user_id` | `EVENT_CONSULTANT_ACTION` |
| `get_room_users` | `{ event_id }` | yes | — | `GET_ROOM_USERS` |
| `send_message` | `{ message, eventId, name, userId }` | yes | `receive_message` → `eventId` room | `SEND_MESSAGE` / `RECEIVE_MESSAGE` |
| `join_waitlist_live_event` | `{ eventId, formData }` | yes | `user_joined_waitlist` → consultant room | `JOIN_WAITLIST_LIVE_EVENT` / `USER_JOINED_WAITLIST` |
| `call_next_user` | `{ eventId }` | yes | `consultant_joined_chat` → `user_id` room | `CALL_NEXT_USER` / `CONSULTANT_JOINED_CHAT` |
| `get_waitlist_users` | `{ eventId }` | yes | — | `GET_WAITLIST_USERS` |
| `leave_live_event` | `{ event_id }` | yes | — | `LEAVE_LIVE_EVENT` |

Outgoing: `receive_message`, `user_joined_waitlist`, `consultant_joined_chat`,
`session_ended_leave_chat` (the last is **commented out** in two Node spots —
`live_event.js:246` and `:409`; keep it defined but do not emit it until Node does).

## Faithful quirks to preserve

- **Event name spellings stay exactly as Node** — including the hyphenated
  `get-session-details` and `get-blocked-chats-ranges` living next to snake_case siblings.
- `user_cancel_session` defaults `status` to `canceled` when the client omits it.
- `session_switch_permission` emits `listening_session_switch_permission` to **both** the
  consultant and user rooms on **every** branch (success, permission-denied, error) — do not
  "optimize" to a single target.
- `session_ended_leave_chat` emits are dead code in Node (commented) — Java keeps the constant
  but must not emit until Node re-enables them.
- Rooms are raw id strings (`id.toString()`), never prefixed — the Redis bridge depends on both
  stacks using identical room names.

## Activation gate (Done-when, from PROMPT 6)

A Socket.IO client script under `contract-tests/socket/` connects to **both** the Node and
Java servers, replays the same incoming events, and asserts the received events + payloads are
identical; then a two-phone live call test passes. Until that runs on TEST with `SOCKET_ENABLED=true`
on a canary only, every switch above stays **false** and this file is the audit-of-record, not a
go-live sign-off.

**Not yet done (blocked on a running TEST Node peer + TEST Redis):**
- [ ] `contract-tests/socket/` client parity script (connect both, diff received events)
- [ ] Two-phone call soak (timer/settlement owned by Node while Java shadows)
- [ ] Redis `socket:io:emit` bridge round-trip (Node room ← Java emit and vice-versa)
