# Contract-test harness

Guarantees each migrated Java `/v2` endpoint returns the **same** response as the
current Node service before it goes live. No npm dependencies — uses Node 18+'s
built-in `fetch`.

## How it works

1. **Record** golden responses from the current Node service (source of truth).
2. **Replay** the identical requests against the Java service.
3. **Normalize** (strip volatile fields) and **deep-diff**; any mismatch fails.

An endpoint may only be enabled on `/v2` when its diff is 100% clean. Wire `run.js`
into CI as a required check.

## Usage

Tokens/secrets come from env vars (never hard-coded in fixtures — fixtures use
`${USER_JWT}` placeholders). Use a TEST account token and the TEST Node server.

```bash
# 1) Record golden responses from the TEST Node server
NODE_BASE_URL=https://<test-node-host> USER_JWT=<test-user-token> node record.js

# 2) Start the Java service (locally or in the test env), then diff
JAVA_BASE_URL=http://localhost:8081 USER_JWT=<test-user-token> node run.js
```

`run.js` exits non-zero if any case differs, printing the exact field paths.

### Write-gating (mutations, SMS, money)

Cases that change state are marked `"write": true`. Both `record.js` and `run.js`
**skip** those cases unless `RUN_WRITES=1`, so a default run exercises read-only
parity and never books a call, mints an OTP/SMS, pushes FCM, or moves money. Replay
writes only against a disposable TEST target with the relevant kill-switch on:

```bash
RUN_WRITES=1 NODE_BASE_URL=https://<test-node> USER_JWT=<t> CONS_JWT=<t> node record.js
RUN_WRITES=1 JAVA_BASE_URL=http://localhost:8081 USER_JWT=<t> CONS_JWT=<t> node run.js
```

Legacy fixtures written before the `write` flag are unaffected (they run as before).

## Files

- `fixtures/*.json` — one array of cases per module. Each case has `name`,
  `nodePath` (real Node path, e.g. `/api/master`), `javaPath` (`/v2/master`),
  `method`, `headers`, optional `body`, an `ignore` list of dot-paths to skip
  (supports `field[]` for every array element and `*` for any key), optional
  `write` (true → gated behind `RUN_WRITES=1`), and an optional human `note`.
  Query params must be baked into `nodePath`/`javaPath` (the harness does not add them).
- `golden/` — recorded Node responses (git-ignored; may contain real data).
- `normalize.js` / `diff.js` / `lib.js` — the machinery.
- `record.js` / `run.js` — the two entry points.
- `socket/` — socket.io parity harness (`app-parity.js`) that replays the
  `SOCKET_PARITY.md` event sequence against the Node and Java `/app` namespaces and
  diffs the received events after normalizing ids/timestamps/tokens. Has its own
  `package.json` (needs `socket.io-client`) and `README.md`. Same `RUN_WRITES=1`
  gate for the emit steps that mutate state.

## Adding an endpoint

Add a case to the relevant fixtures file (or a new file), `record.js`, port the Java
endpoint, then `run.js` until green. The two parity unit tests in the Java project
(`CryptoUtilTest`, `JwtServiceTest`) always run alongside as the crypto/JWT gate.
