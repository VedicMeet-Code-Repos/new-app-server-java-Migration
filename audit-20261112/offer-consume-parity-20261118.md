# Offer consume source/persistence parity — spec77, 18 November 2026

**Verified increment delivered at15:03:30 IST. Full migration remains
NOT_CERTIFIED / NO-GO; this is not production or human sign-off.**
Full default14,504 passed/450 suites;57 native business methods passed twice.
Package and complete1,218-input delivery fingerprints match the tested copy.

## What was actually investigated

This increment fixes the Java service behind offer selection, not the whole
migration. It adds no route and certifies **zero additional complete Node-versus-
Java HTTP endpoints**. The tests call the real service/store or inspect generated
queries; HTTP authorization, encrypted-body parsing, gateway rewriting, mobile
rendering and Socket.IO/provider transport are not exercised by the new cases.

Read-only cached production references, not a fresh fetch or deployed-SHA claim:

- Node: `735a12d3fe1001453d4e97cc58448fa77a7cd2f1`.
- User app: `a70b65fdb6ed8dd92293e4b95bc3da6326443c9b`.

Path: app `src/hooks/useOfferEngine.js` -> `src/services/offer.service.js` ->
`POST /api/v1/offers/consume` -> offer controller -> Node
`rest-apis/modules/offer/services/offer-consume.service.js` -> user, completed
waitlists, offer rule, user offer/coupon state. Java's gated equivalent remains
`POST /v2/v1/offers/consume` -> `OfferController` -> `OfferConsumeService`.
Its Redis user/rule locks are unchanged and mocked in these new tests. Offer
selection does not itself change wallet/ledger or a billing timer. The follow-up
rule reads the existing `added_to_wallet` waitlist log; it does not initiate a
recharge, refund, notification or provider call.

## Confirmed application defects and repairs

1. **Conflicting MongoDB update operators.** Java's fallback upsert assigned
   `isExhausted` in both `$set` and `$setOnInsert`. Real MongoDB rejected it with
   error40, which Java translated into its generic consume failure. The corrected
   native baseline reproduced this in five scenarios. Limited rules now receive
   the false default on insertion only. Unlimited rules explicitly clear it under
   `$set`, without a duplicate insert default. Existing usage is not reset and
   limited-rule exhaustion is not silently cleared during a variant change.
2. **Missing first-consultation recharge rule.** With exactly one completed
   consultation, Node checks this actor's completed private-call waitlist for
   `logs.callStatus:added_to_wallet`, then writes `timesUsed:1,isExhausted:true,
   isActive:false`. Java omitted the branch; native storage remained active and
   unexhausted. The same actor-scoped query/update is now present. Another user's
   marker and a count of two must not trigger it. Source updates storage without
   mutating its already-returned Mongoose document, so that response/storage
   distinction is preserved deliberately.
3. **Missing ODM defaults and update shape.** New states now carry source
   Mongoose `__v:0`. Responses default absent `timesUsed`/`isExhausted` to0/false
   without writing those defaults onto an existing raw row; explicit nulls are
   retained by the implementation. Source timestamp operator paths are replayed
   on non-upsert updates as well. Timestamp instants need not be identical.

There is still no increment-on-selection: Node's `$inc:timesUsed` is commented
out. No new wallet/refund/price/timer policy, response DTO/message/status mapping,
production index or collection, runtime owner, execution flag or transaction
boundary was introduced. The approved one-atomic-refund behavior is unchanged and
its existing native cases are included in both complete runs.

## Reference evidence and comparisons

`tools/generate-offer-consume-fixtures.cjs` extracts the actual pinned Node
consume function, state schemas and time-window helper. It runs Mongoose8.14.1;
version and source/install lock integrity metadata match. It runs in Node.js but
does not bootstrap the Node application or load environment/config/secrets. Collection transports are synthetic and
the script's require dependencies are allowlisted. This is not a real Node HTTP
server/provider run, nor an independent reimplementation of the business function.

The generated fixture captures actual ODM filters, update operators, insertion
defaults, timestamps and returned-state observations. Native tests independently
execute its compiled writes on reference collections, then run Java on equivalent
rows and compare stored offer/coupon state and response values. Both sets live
only inside the runner-owned synthetic audit database. This extra native replay
checks the in-memory reference transport rather than treating it as MongoDB.

Only generated row `_id` and clock instants are normalized in stored-state
comparison. Foreign IDs, field presence, BSON dates, counters, flags, nulls and
schema defaults are retained. Unit comparisons recursively normalize BSON
Document/Java Map wrappers and equal numeric query bounds (3 versus3.0).
Every native scenario also checks that wallet301 and an empty wallet ledger stay
unchanged, and both mocked lock tokens are released.

## Test results

| Check | Verified result | Limit |
|---|---|---|
| Corrected red default baseline |22 cases,11 failures,0 errors/skips | Application Java still unchanged |
| Corrected red native baseline |10 cases,6 failures,0 errors/skips | Five native error40 cases; one missing recharge write |
| New default source regressions |22 passed | Responses, compiled mutations/defaults, actor marker query |
| New native consume group |10 passed | Real MongoDB storage/source replay; Redis locks mocked |
| Complete native allowlist |57 passed twice |57 distinct of379 written native business methods;322 not run |
| Pure harness guards |21 passed separately | Not21 additional native business methods |
| Full default suite |14,504 passed/450 suites;0 failures/errors/skips/stale reports | Finished15:02:14 IST; default storage/provider doubles remain doubles |
| Package |Built;913 application entries,912 unchanged vs spec76 | Only OfferConsumeService.class differs; no new/removed application entry |
| Frozen inputs / delivery |All1,218 scoped inputs match; nine input/guide paths delivered | Not a deployed-SHA or production-release assertion |

Native composition is37 payment, five cancellation, five other offer and ten
new consume methods. Repeating57 does not mean114 distinct methods. Payment
provider status/delivery and reward seams remain mocked as documented in spec76.
Actual service Mongo reads/writes and the selected transaction boundaries are
real on single-member Windows MongoDB Community8.0.38, not Atlas/Linux/multi-node
failover proof. No new concurrency/load claim is made by the consume cases.

The complete native runs finished14:54:44 and14:56:53 IST (103.6s/96.81s test
time); focused default14:50:53, focused native14:52:12 and guards14:52:34.
Full-default Maven finished15:02:14; the450 XML reports were all freshly written
after the run began14:57:30. Package finished15:02:47. Every one of five attempted
owned Mongo children, including both failed baseline attempts, was stopped.

Scoped input SHA256:
`704F806994043793DB0E895CD4ADFEFD11A5A12DDD41D2E2B2C17493A36BD121`.
JAR SHA256:
`CA0A083F5BDFFB0255B4B4BDADA7F874D87B58E70882381B73D9AB67DCF05B19`.
The package excludes native helpers, Mockito/Testcontainers and actual
application-local/prod YAML. No other application class/resource changed.

Delivered paths: OfferConsumeService, ConsultationDatastoreTest, both owned-Mongo
test helpers, the owned runner, new source-fixture generator/JSON/default test,
and OWNED_MONGO_QA.md. That is eight scoped code/test/tool inputs plus one guide.
No pom, production application resource, index or collection DDL changed.

Earlier scaffolding-only failures are retained, not counted as application bugs:
the schema loader initially supplied a custom Date class; that setup was corrected.
The first test comparisons used BSON Document.equals against ordinary Java Maps,
so identical response contents failed; recursive value comparison fixed that.
Equal numeric query bounds were normalized without dropping any field/branch.
The corrected red baseline above was rerun before changing application Java.
An earlier interrupted attempt with no terminal results remains unverified.
Both corrected failing baseline reports/logs are retained separately from passes.

## Remaining gates — explicitly not solved

- Global discount coordination across consume/manual apply/impression/stale
  cleanup/removal/completion/recharge/admin writers. Fixing one upsert is not a
  global lock/transaction protocol. Existing consume partial-write failure behavior
  is not made atomic by this patch.
- Dirty/missing-phone counts, actor/rule authority, account/privacy and financial
  policy review. Source quirks are not permission for production execution.
- The other322 native business methods, real Redis/billing-clock/lease behavior,
  full Node/Java HTTP/socket/mobile contracts and real TEST providers.
- Multi-node failover/unknown commits,100-user load/soak, backup restore, gateway
  canary/cutover and human financial/release sign-off.

All execution gates remain default OFF and owners unchanged. Docker is not
started. Legacy Node and Git branch/index/history/configuration are untouched;
Java working-tree changes are the intended deliverable. Existing services and
shared/production data or providers are untouched. Passing local tests is not migration certification.

## Rerun and rollback

Use the Java project's `OWNED_MONGO_QA.md`: select `-Group consume` for the ten
new native cases or `-Group all` for57. Use `run-consultation-qa.ps1 -Test
OfferConsumeNodeParityTest` for22 pure/default cases; omit `-Test` for the full
default suite. Use a fresh dedicated `qa-*` build/log path outside the repo, the
reviewed portable Mongo binary and offline dependency cache. Under USERPROFILE,
the dependency locations are `vedicmeet-build/tools/mongodb-8.0.38/bin/mongod.exe`,
`vedicmeet-build/apache-maven-3.9.16/bin/mvn.cmd` and `vedicmeet-build/repo`.
The guide records the pinned binary SHA256 and package verification procedure.
Do not use the full
unselected `-Datastores` suite while Docker must remain stopped. Do not inject
Atlas/production URIs or provider credentials.

For normal startup later, follow SETUP/README only with isolated TEST Mongo/Redis,
synthetic accounts and explicitly reviewed flags; this checkpoint does not start
or deploy the complete Java application. Keep production routing on Node.

Originals, including the six tracking documents, were backed up and hash-checked
before edits in:
`C:/Users/tiwaris5/vedicmeet-build/delivery-backups/offer-consume-20261118-e021f4f376`.
The machine receipt `audit-20261112/offer-consume-verification-20261118.json`
records the exact nine delivered paths,12 original backup paths/hashes, new-file
flags and complete input manifest digest. Six project tracking documents are
updated separately; their final hashes are recorded in the same receipt.

Rollback must restore only these backed-up paths after checking for later user
edits. For a newly added test/fixture/generator with no original backup, first
verify its current hash still equals the delivered hash and review its removal
with the owner. No files were deleted by this work. Never reset the worktree or
delete unrelated files/data. Execution stays gated OFF throughout rollback.

A fresh document reader correctly distinguished focused/native/default coverage,
zero new HTTP endpoint certification and NO-GO. Its wording feedback clarified
Node runtime versus application bootstrap, Git metadata versus Java working-tree
edits, and dependency/backup locations. This was document comprehension testing,
not an independent implementation review or human release sign-off.
