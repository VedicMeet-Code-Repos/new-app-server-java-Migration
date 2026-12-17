# In-call recharge clock handoff — 14 November 2026

Status: locally implemented and clean-tested, including the bounded coordinator
retry follow-up. Real datastore/runtime proof remains absent. Earlier 9,365 and
9,273 clean results are superseded baselines, not the current-source evidence.
Full migration remains NOT_CERTIFIED / NO-GO. All execution defaults remain OFF.

## Verified result

- FINAL CLEAN BUILD SUCCESS: **9,370 passed, 0 failures/errors/skips, 303 suites**,
  480 main and 305 default-test source files compiled; 3m21s, finished
  14-Nov-2026 22:16:08 IST. Log: `maven-recharge-final-verified-20261114.log`.
- Build: `C:/Users/tiwaris5/vedicmeet-build/runs/qa-recharge-final-20261114`.
  Totals: `verification-summary.json`. The full Spring bean-context test passed;
  it uses closed loopback datastores, not real integration success.
- Datastore profile: current **122 @Test methods compiled**, then Docker setup
  failed BEFORE ANY method executed, **1 setup error, 0 skips**. No real Mongo
  rollback/concurrency/Redis-Lua success claimed. Log:
  `maven-recharge-final-datastore-20261114.log`.
- Source helper corpus: eight actual pinned Node executions with synthetic numeric
  records, not a running Node server or provider. Regenerate with the checked-in
  generator; no app bootstrap, credentials or external connection is involved.
- Static inventory: **706 Java mappings / 785 Node route declarations**, 415
  immutable Node JS sources, consultation presence 69/69. This is not an endpoint
  behavioral-certification total or completion percentage.
- First focused run exposed a mocked collection return cast; corrected fixture,
  then **164 focused tests passed**. The next full run exposed an impossible mock
  row returned despite its status predicate; modeled the actual query and asserted
  its status/generation/token fence, plus added the real-datastore scenario. No
  financial assertion was removed or weakened. Failed/intermediate logs retained.
- The coordinator follow-up's four new tests initially lacked the source-default
  completion policy in their shared fake. Corrected setup, then seven focused
  coordinator tests passed; the final clean run additionally includes the eighth
  ambient-transaction guard test. No production policy or financial assertion was
  changed to make a test pass. The five new retry regressions all pass.
- No main/test/fixture/config edited after the final clean run began. Only audit
  documentation/generated evidence was updated. Legacy Node tracked/staged diffs
  are clean; no git-state change or production data/provider/configuration change.

## What was broken

The shared wallet path changed Redis inside the Mongo money transaction. If a
later ledger write failed, money could roll back while call time did not. The
separate Razorpay webhook credited without the same ongoing-session extension.
The previous helper also rounded source fractional seconds to whole seconds.
Finally a recharge could invalidate a settlement's quoted duration/held amount.

## End-to-end mapping and fix

Mobile recharge/create -> provider confirmation (mobile/internal/callback or the
signed Razorpay crediting webhook) -> transactional wallet credit and ledger ->
original progressing waitlist -> durable Java timer + private recharge receipt ->
separately gated Redis handoff -> original timer resumes timeout eligibility.
The source helper creates no new socket or push event; none is invented here.
Join-payload roomId remains threadId; these internal clocks use waitlist._id.

Cached production Node source is 735a12d3fe1001453d4e97cc58448fa77a7cd2f1,
not a claim about the deployed SHA. Only the isolated helper was executed with
synthetic models/timer in a Node VM; no legacy bootstrap or external system ran.

## Main code changes

- `WalletService`, `MongoWalletStore`, `WalletStore`: allocate the credit ledger
  ID, persist it before extension admission, and pass base coins (not bonus).
- `PaymentWebhookService`, `WalletGateway`, `MongoWalletGateway`: same ledger-bound
  admission inside the captured-payment transaction. Duplicate captures cannot
  create a second extension. No provider, signature, ownership or invoice bypass.
- `OngoingSessionExtensionService`: Mongo-only admission seam; no Redis write.
- `RechargeExtensionStore`: MANDATORY outer financial transaction for staging;
  immutable ledger identity, no-active-call no-op receipt, original call/timer
  binding, atomic session increments, pending cumulative absolute deadline,
  leased retry/review and transactionally fenced checkpoint after Redis.
- `RechargeClockPlan`, `RechargeClockRepository`: preserve fractional seconds;
  round only milliseconds. One Lua script checks owner/attempt/parties/rejoin,
  retirement/terminal state, revision/sequence/group and known clock type. Apply
  an absolute deadline, never add a duration again on replay or shorten an
  unknown newer clock. Missing runtime requires review, not assumed completion.
- `RechargeExtensionWorker`, `RechargeSafetyGuard`: default-OFF handoff, bounded
  batches/retries, no sensitive error persistence, explicit Java ownership gate.
- `JavaCallTimerService`: initial acceptance recovery cannot overwrite a pending
  recharge. The old timer lease is invalidated in the money transaction.
- `MongoRedisCallCompletionStore`, `CallCompletionStore`: financial quote CAS;
  still-live changed quote throws retryable StaleQuote, never DUPLICATE. Workers
  retain retry work. `CallCompletionService` retries that specific conflict up to
  three times outside the rolled-back transaction, reloading finance while pinning
  original attempt/start/rejoin/end time. No blind retry of other exceptions, no
  automatic terminal reopening, no extra billing for time spent retrying. Repeated
  contention remains an explicit error/retry job, not a success acknowledgment.
  An inherited transaction propagates the conflict to its owner rather than
  attempting to retry inside a rollback-only transaction.
- `AppConstants`, application placeholders, `.env.example`, QA runner: additive
  private collection and PAYMENT_RECHARGE_EXTENSION_ENABLED=false isolation.

## Tests and evidence categories

New tests cover actual isolated Node arithmetic fixtures, fractional/boundary
math, ledger-before-extension order, bonus exclusion, source logs, duplicate and
no-call replay, default-OFF, owner/attempt binding, timeout claim invalidation,
pending-plan accumulation, lease/review/checkpoint routing and stale settlement.
Driver mocks test query shape/fault propagation, NOT real rollback or concurrency.

The real datastore profile additionally contains financial rollback, webhook
producer, duplicate/parallel credits, Redis success before checkpoint, absolute
deadline repair, old sequence versus new, retirement/terminal/persistent key,
expired deadline, and stale-settlement tests. Their existence/compilation must not
be presented as execution if Docker setup fails.

## Activation, operations and rollback — not performed

Feature is OFF and requires global writes, call execution and exclusive Java call
ownership. Mixed-owner/corrupt state fails closed or enters REVIEW_REQUIRED,
instead of extending an arbitrary Node clock. This is an intentional safety
deviation from Node's swallowed errors and read/overwrite timer arithmetic.

Before any activation: TEST Mongo replica-set and actual Redis Lua must pass;
review private collection/index installation, recovery alerts and review/drain
procedures; test accepted scheduled rejoin/end races, recovery after JVM/Redis
restart, Node/mobile/provider compatibility and 100-user load/soak. Do not enable
because local unit tests pass. No production datastore/provider was contacted.

Rollback is NOT deleting data or turning the worker off with pending timers.
Stop routing new ownership, drain/repair outstanding receipts and pending timer
plans, reconcile wallet/ledger/session state, then disable/change owner under the
reviewed runbook. Retain receipts and persistent revision fences while any old
worker or delayed financial replay can exist. Never blindly refund/recredit.

## Open outside this patch

Invoice/email/CleverTap delivery/recovery, reconciliation selection/late-success
behavior, pending failed-payment-attempt policy decision, full remaining migration
contract coverage, actual provider/mobile/runtime/load/canary proof remain open.
The approved single scheduled-cancellation atomic refund is unchanged.

## Reproduce locally (TEST isolation only)

Run PowerShell from `new-app-server-java`. The QA runner supplies fake,
process-scoped values and closed loopback datastore ports, forces execution
switches OFF and never imports the project's actual .env. The isolated Maven
cache/install must exist; on a fresh machine provision those first rather than
pointing at production. `-Offline` means use already-cached build dependencies.

```powershell
# Full local unit/HTTP/bean-context regression; no live datastore is claimed.
.\tools\run-consultation-qa.ps1 -Offline -Clean `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-recharge-final-20261114 `
  -LogFile audit-20261112/maven-recharge-local-rerun.log

# Separate actual Mongo replica-set/Redis profile; requires local Docker.
.\tools\run-consultation-qa.ps1 -Offline -Datastores `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-recharge-final-20261114 `
  -LogFile audit-20261112/maven-recharge-datastore-rerun.log

# Regenerate the synthetic source-helper corpus only; no server/dependencies boot.
node tools/generate-recharge-fixtures.cjs
```

`compose.audit.yml` and QA runner `-SmokeStart` are the loopback-only local-start
path (ports 37017/16379 and HTTP 18081). Inspect their test-only configuration,
provision those isolated local services, then invoke the runner with `-SmokeStart`.
Starting a JVM with gates OFF is not proof that a consultation/payment works.
Do not use the historical README/local .env as permission to attach to shared data.

For a **new synthetic vm-audit stack only**, the local-start sequence is:

```powershell
docker compose -f compose.audit.yml -p vm-audit up -d
docker compose -f compose.audit.yml -p vm-audit exec -T mongo-audit mongosh --quiet --eval 'rs.initiate({_id:"auditRs0",members:[{_id:0,host:"localhost:27017"}]})'
# Wait until that synthetic replica set reports a writable primary, then:
.\tools\run-consultation-qa.ps1 -Offline -SmokeStart `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-recharge-final-20261114 `
  -LogFile audit-20261112/maven-recharge-start-local.log
```

Do not reconfigure an existing/shared replica set or reuse production volumes.
This sequence was NOT executed here because Docker is unavailable. It is a local
disabled-gates start procedure, not authorization to send real SMS/payments/calls.
