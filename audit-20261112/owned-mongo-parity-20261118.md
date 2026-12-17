# Real MongoDB verification without Docker — spec75

18 November 2026. Tooling delivered at **09:25:25 IST**. Full application
migration remains **NOT_CERTIFIED / NO-GO**. This is a verified subset, not a
claim that the remaining migration has been completed.

## Results

| Check | Verified result | What it does not prove |
|---|---|---|
| Complete default suite | 14,482 passed; 449 suites; zero failures, errors, skips or stale reports | Real datastores/providers for mocked cases |
| Native business cases | Ten distinct cases passed twice on fresh owned MongoDB replica sets | Remaining 353 of 363 datastore methods; Redis or full E2E |
| Safety guards | Twenty cases passed separately | Additional business coverage |
| JAR | Built; 913 application entries byte-identical to spec74; five required classes present | Release approval or operational correctness |
| Delivery | All 1,215 scoped inputs match tested source; two originals backed up | Deployed/live-service identity |

Default Maven finished **09:23:10 IST**, 4m48s. Guard run finished09:14:18.
Native runs finished09:16:47 and09:18:13, with zero failures/errors/skips.
Package finished09:24:02. The ten repeated methods count as TEN distinct cases,
not twenty. All 363 native business methods compiled; 353 were not executed.

## Source and unchanged runtime

Read-only cached Node `origin/production`:
`735a12d3fe1001453d4e97cc58448fa77a7cd2f1`. No fresh fetch or deployed-SHA claim.
The existing mobile refresh path reaches offers/active -> active-offer service ->
users/waitlists/coupon/offer state and rule collections. Cancellation reaches the
socket session store -> transactional claim/wallet/ledger/outbox. Selected tests
exercise the store/service portions, not a running mobile/HTTP/socket journey.

No main Java, pom, application resource, HTTP/socket declaration, model/index,
provider transport, timer policy, ownership or production execution flag changed.
All packaged `BOOT-INF/classes` entries match spec74 byte-for-byte. Native test
helpers/Testcontainers dependency and actual local/prod YAML are absent from the
JAR. This increment verifies the earlier approved single atomic refund; it does
not introduce another refund implementation or move actual customer money.

## Changes and findings

- `tools/run-owned-mongo-qa.ps1`: optional local, pinned, owned-process runner.
- `tools/run-consultation-qa.ps1`: explicit test-only opt-in; disallow clean,
  smoke and Docker combinations while the owned test server is active.
- `OwnedMongoTestInstance.java`: fail-closed process/path/hash/control/replica
  identity and exact reviewed-method allowlist, without arbitrary URI input.
- `OwnedMongoTestInstanceTest.java`: twenty pure validation cases.
- `ConsultationDatastoreTest.java`: bootstrap selects the owned server before
  any Testcontainers construction; existing full Docker mode remains unchanged.
  Extend the manual-coupon case as below. Other business test methods unchanged.
- `OWNED_MONGO_QA.md`: reproducible commands, dependency provenance and limits.

The first native attempt failed the server-option check: actual MongoDB reports
`replication.replSet`, not the configuration alias `replSetName`. It stopped before
any business case executed. The verifier was corrected and negative guards added;
identity checking was not removed or weakened.

The next attempt executed ten cases: nine passed, one errored because a raw coupon
fixture omitted source-required dates and Mongoose's usage-limit default and used
invalid type TEST. Node and Java aggregate shapes already matched. Production
logic was NOT changed to accept invalid happy-path test data. The test now first
asserts rejection of the incomplete row, then supplies valid fields and retains
all original pricing, mode, default, state and ledger assertions. It additionally
executes the actual captured Node aggregate from the pinned source fixture on the
same MongoDB rows and compares results: exact date boundaries, expired/future
coupons, zero/available usage and projection defaults.

The source fixture is a captured actual Node query, not a live Node HTTP server.
Failed/interrupted/wrong-profile orchestration logs remain retained and are NOT
counted as passing application runs. Missing test selections still fail Maven;
no failIfNoSpecifiedTests or skip-on-missing-Docker workaround was introduced.

## Ten real-database cases exercised

1. Selected system-offer plus all manual-coupon removal preserves usage counters.
2. Second-collection failure rolls back first-collection deactivation.
3. Waiting cancellation/retry preserves historical discount usage and no refund.
4. Concurrent scheduled cancellation produces one claim/refund/ledger row; a
   retry does not credit again. Synthetic fixture: five minutes at four coins,
   wallet50 ->70. A loser may return no claim or a known aborted write conflict;
   this does not certify unknown-commit recovery or automatic request retries.
5. Outbox failure rolls back session status, wallet and ledger together.
6. Consultation-statistics facet separates String failure IDs, private-phone and
   latest-device counts.
7. Segment joins read synthetic topups/failures without changing wallet/waitlists.
8. Eligible joins honor the failure segment and source daily-window parsing.
9. Manual-coupon aggregate retains fixed pricing/modes/defaults and matches the
   captured source query, including date/usage boundaries.
10. Active system-offer join returns all active rule variants, not just selection.

Native Mongo transactions are real. Redis/provider collaborators used by these
reviewed cases remain mocked. There is no Redis emulator or claim of full
application transaction, callback, notification or clock correctness.

## Safety, dependency and cleanup

Docker was left stopped. Official MongoDB8.0.38 Windows ZIP was checked against
the vendor-published `.sha256`, its local archive digest and detached PGP signature
using the TLS-published8.0 key in a separate QA keyring. The EXE is **NotSigned**
under Windows Authenticode; no claim of Windows signing or personal web of trust.
No installer, existing service, OS-security policy, trust store, firewall or PATH
change. See the guide for exact URLs, hashes, key fingerprint and prerequisites.
The existing Maven cache was not independently supply-chain-audited here.

Each run used a new nonce data directory, unique single-member replica set and
owned process bound only to127.0.0.1 on an ephemeral port. The runner checks port
ownership; Java rechecks PID/start/executable/hash/path/launch options and replica
identity before initiating/writing, each test and dropping synthetic audit_* data.
Only the exact reviewed method allowlist is accepted. No shared/production DB,
Redis or provider request was made. All four attempted Mongo children, including
the failed attempts, have `OwnedProcessStopped:true` receipts. No MongoDB child
remains active. Dependency/log/data artifacts were retained, not deleted.

## Delivery and reproducibility

Two replacements, three new test/tool inputs and one guide delivered identically;
two originals backed up/hash-checked at:
`C:/Users/tiwaris5/vedicmeet-build/delivery-backups/native-mongo-20261118`.
Six project tracking/spec documents were separately backed up before updating.
No legacy or Git state was modified. Normal default tests remain isolated;
unselected full datastore mode still needs Docker and must fail without it.

Frozen input count: **1,215** (src/tools/pom; actual local/prod YAML excluded).
Digest: `2DA77F684A512E8F849F684B5130161D687A82BAFB3ED3B0C5B4CB04E0D42B5B`.
Baseline:1,212 / `F348B15D17EDE2D28BD0A40355E94F3B2E76F3535A0D918A0310EE5E2BDB46C1`.
JAR: `249BB533AD8ACEBE2E69E68CCE15A7F255FF2F74CE9AA07FA67156E2C3114850`.

Run instructions: **OWNED_MONGO_QA.md**. Evidence in this directory:
`owned-mongo-verification-20261118.json`, `owned-mongo-native-selected-cases-20261118.json`,
`owned-mongo-default-results-20261118.json` and the `maven-owned-mongo-*` logs.
The independent documentation reader found three operator ambiguities; binary
scope, checksum provenance and receipt/control locations were clarified and
rechecked. This is a clarity check, not an independent code/security sign-off.

## Still required for the complete migration

The remaining353 datastore methods; real Redis timers/workers; complete Node/Java
HTTP/socket/mobile contracts; TEST provider transports; Linux/Atlas multi-node
failover/unknown-commit recovery; 100-user load/soak; backup/restore; global
consume/apply/stale-state/completion/recharge writer coordination; authority/
privacy and human financial/release approval. No production activation, canary,
traffic switch or deployment was performed. **Full migration remains NO-GO.**
