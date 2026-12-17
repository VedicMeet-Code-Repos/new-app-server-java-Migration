# Legacy support refund: prevent invented Java money movement

Status: **8,162 tests passed**, zero failures/errors/skips, **262 suites**, in a
CLEAN isolated compile/test run. Focused run: 195 passed. NOT production approval.
The full migration remains NOT_CERTIFIED / NO-GO.

The updated datastore profile COMPILED **71 methods**, then failed Docker setup
BEFORE any method executed: **0 executed, 1 setup error, 0 skips**. No passed
database/concurrency coverage is inferred from that setup failure.

**This is NOT the approved atomic scheduled-session cancellation refund.** That
separate protocol is unchanged. No working legacy support refund is introduced.

## What was found

Both Node POST `/api/v1/support/refund/amount` and
`/api/admin/support/refund/amount` call the same `support.js` method. In cached
production `735a12d3fe1001453d4e97cc58448fa77a7cd2f1`, its wallet helpers reference
bare `dataEncryption`, but the module only imports the `Cryptography` object.
There is no local binding; explicit named global-assignment search also found
none. This is cached-source evidence, NOT a verified deployed-server diagnosis.

An oracle executing those actual methods with actual pinned Mongoose/CryptoJS,
synthetic encrypted wallets and fake read models returns
`dataEncryption is not defined` for otherwise valid consultant/admin requests.
It records **zero financial writes across ten cases**. Earlier checks yield
missing support/form, already-refunded, missing-wallet and malformed-ID failures.
The oracle does NOT inject the missing function or load the full Node app/creds.

Java had mistakenly made that path successful: mobile support independently
updated both encrypted wallets and wrote ledgers, while admin additionally
updated the embedded users/consultants balances. Those extra embedded updates
are absent from Node even in its unreachable intended code. Enabling the port
could therefore invent a financial effect rather than migrate current behavior.

## Changes and review map

- `support/LegacySupportRefundService`: shared read/precondition/decryption/failure
  path. No insert/update/delete, wallet mutator, timer, notification or provider.
- `support/SupportService`: delegates legacy refund to the shared service; removes
  its old independent wallet/ledger/form writes and wallet-mutator dependency.
- `admin/AdminSupportService`: same delegate; removes its invented embedded
  balance changes, separate transaction/quote logic, wallet writers, ledger
  writer and Java-only waitlistId alias.
- `support/LegacySupportRefundValidation`: pinned requestFrom enum, required
  strings, conditional customerSupportId, unknown/type/empty handling. Validates
  a merged/decrypted COPY, as Node does, without replacing raw handler input.
- Mobile/admin controllers: source HTTP 400 validation failures (error=false,
  array result), generic HTTP 500 decryption/validation failures, and HTTP-200
  handler failures (code=500, object result). No success refund is fabricated.
- QA tests/generator, config/helper comments and migration evidence: replaces
  the old unsupported successful-refund assumption with actual source behavior.

Read path: consultant Networking.ts contains the legacy URL; the inspected
order-history controller actually uses modern `/cons/session/refund_waitlist_*`
routes. Server legacy route -> authorization/Joi -> shared service -> support
query/form -> encrypted wallets -> observed failure. No Redis/timer/push work.
Do not redirect modern waitlist IDs into `consultantformrequests`.

## Proof and limits

- Ten captured source cases are tested through BOTH Java service wrappers (20).
- 136 actual mobile/admin Joi cases cover field and conditional validation.
- HTTP tests cover auth/role denial, master/default gates, validation/decryption
  envelopes, query precedence, raw encrypted-body handling and source failure.
- The former hand-written test asserting a successful Java refund contradicted
  the executed source. It was replaced by delegation/no-mutation regressions,
  not used as a specification for inventing money movement.
- Initial Java oracle test setup had a Mockito nested-stubbing error; the stub
  construction was fixed. Those setup errors are NOT claimed as application bugs.
- The real datastore profile adds a repeat/both-channel case asserting unchanged
  ciphertexts, embedded balances, form flag and ledger. Compilation/execution
  is separate from mocks: it compiled, but Docker discovery prevented execution.

Final evidence: `maven-support-refund-verified-20261113.log` (clean default suite),
`maven-support-refund-datastore-20261113.log` (failed Docker setup), and
`verification-summary.json` (current totals/gates), all in this audit folder.

These are selected-method/model/Joi and local Java contract checks, not running
Node-vs-Java server parity. Async error precedence with malformed downstream
data can depend on completion timing; corrupted-wallet crypto error text and
every live interleaving are NOT certified by these canonical cases. Actual
deployed source SHA, complete model/index parity, TEST providers and load/soak
remain separate gates. No production Mongo/Redis/provider was contacted.

## Run in the isolated setup

```powershell
./tools/run-consultation-qa.ps1 -Offline -Clean `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-legacy-support-refund-20261113 `
  -LogFile audit-20261112/maven-support-refund-repeat.log

# Requires an already working local Docker engine. A setup failure is not a pass.
./tools/run-consultation-qa.ps1 -Offline -Datastores `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-legacy-support-refund-20261113 `
  -LogFile audit-20261112/maven-support-refund-datastore-repeat.log
```

The optional generator uses EXACT mongoose 8.9.3, Joi 17.13.3 and CryptoJS 4.2.0
from an isolated development cache, with install scripts disabled. It reads the
pinned Node Git objects and uses a test-only crypto key, not `.env`/credential
files. Do not boot the production Node service to regenerate these fixtures.

## Follow-up / rollback

Keep all existing execution defaults false; route production to its current
owner. A rollback must NOT re-enable the prior Java-only successful refund.
There is no data migration, automatic reversal, historical correction or new
receipt collection in this fix. If a previous Java build was used with money
writes enabled elsewhere, reconcile its wallets/ledger/forms before retrying
or reversing anything; no such live investigation was performed here.

Repairing this separate LEGACY product feature requires an explicit decision,
authenticated owner/admin checks (body requestFrom is not authority), atomic
claim+both wallets+both ledgers+receipt, source balance ownership and real TEST
rollback/retry/concurrency comparison. Node admin's influencer-reversal block is
after the failing await and currently unreachable; re-audit it if that failure
is deliberately repaired. No human or production sign-off is inferred.
