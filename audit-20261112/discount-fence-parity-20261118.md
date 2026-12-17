# Per-user discount writer transactions — spec78, 18 November 2026

**Verified and delivered local increment; not a production release.**
Final R4 default suite: 14,510 passed / 451 suites; zero failures, errors,
skips or stale reports. R4 focused suite: 288 passed. Package BUILD SUCCESS.
R3's two complete native67 runs passed. All 757 native-profile inputs are
identical in R4; those runs are explicitly reused, not described as R4 reruns.
This is a Java per-user integrity repair, not complete migration sign-off.
Full migration remains **NOT_CERTIFIED / NO-GO**. Docker stays stopped.

## Defects demonstrated before repair

Real owned MongoDB reproduced four outcomes against the existing writer code:

1. Consume deactivates the previous coupon; a failed offer activation leaves the
   coupon inactive even though the response says failure.
2. Manual-coupon activation failure leaves the previous system offer inactive.
3. A failure applying the first-consultation recharge exhaustion rule leaves
   activation/deactivation half-applied.
4. Consume and manual apply, starting with no active state, can both complete with
   their different families active. Only consume takes the existing Redis lock.

The first four-case control used synthetic injected Mongo exceptions. A stronger
control then used real server validators for the three write failures and a
transaction-session-aware interleaving hook. All four assertions failed again.
The five control business-writer files are byte-identical to spec77; an unused
auxiliary fence class/constant is present for test compilation but is not called
by those control writers. This is not a claim the entire control tree is spec77.
Both control runs and their failing reports are retained, not counted as passes.

## Source and flow

Read-only cached Node production reference:
`735a12d3fe1001453d4e97cc58448fa77a7cd2f1`; user app:
`a70b65fdb6ed8dd92293e4b95bc3da6326443c9b`. No fresh fetch/deployed-SHA claim.
Source: offer routes/controller, offer-consume service, coupon-v2 service/models,
call completion/finalization and recharge reward persistence. App offer engine
uses `/v1/offers/consume|active`; Java retains its gated `/v2/v1/offers/*` mapping.

This repair adds no route and certifies **zero additional complete Node/Java HTTP
endpoints**. It changes Java transaction boundaries, not HTTP DTO/status/message,
price, refund, usage-at-selection or Redis billing-clock policy. The approved
single atomic scheduled refund remains unchanged. Existing source-query/response
assertions are retained, including source's surprising business rejection below.

## What changes in Java

`MongoDiscountWriteFence.touch` requires a real active Mongo transaction bound to
the same MongoTemplate database factory. A transaction flag, unrelated factory or
arbitrary bound object is insufficient. It increments one actor's conflict row
in that transaction before protected state writes. Competing Java transactions
for the same user must wait/abort rather than both committing a mixed snapshot.
There is no global single-user-independent lock document.

Participants:

| Writer | Boundary |
|---|---|
| consumeOffer | Named Mongo transaction; existing Redis locks retained; fence before legacy reads/writes |
| applyManualCoupon, both overloads | Named transaction; source validation preserved before fence; switch writes together |
| getActiveOffer | Named transaction covers stale cleanup and any nested best-offer activation |
| markOfferShown | Named transaction/fence before impression state write, after source rule validation |
| OfferCancellationStore | Existing cancellation transaction now touches the same actor fence |
| ConsultationDiscountFinalizer | Joins winning call-completion transaction; no new completion/retry entry |
| RechargeCouponRewardStore.Mongo.record | Joins reward/payment transaction, including reward replay/bonus-ledger effects |
| MongoSessionOfferStore.consume | Transaction/fence on this internal helper; still NOT called by production booking |

No automatic retry is added. A known aborted transaction may be explicitly retried;
tests check that sequence. Unknown commit must not be treated as a safe abort.
This does not certify provider delivery, automatic request retry or multi-node
failover recovery. Existing framework/driver behavior is not redefined here.

### Preserve complete source business outcomes

Consume catches infrastructure errors into its existing failure Map. Java now
marks those failures and conflicts rollback-only so they cannot commit earlier
writes. Thrown failures also roll back through Spring.

**Do not roll back every success:false response.** Source403/410 business outcomes
remain compatible. In particular, the fully-consumed410 branch deliberately
clears active discounts; its existing native source assertion must still pass.
An initial broad rollback rule failed that assertion. The application rule was
corrected instead of changing the source fixture or its expected stored rows.
Failure atomicity here means infrastructure/exception failure, not rewriting
the source's completed rejection policy.

## Additive data model and rollout requirement

Declared Java-only namespace: `java_discount_write_fences`. This work creates it
only inside runner-owned synthetic audit databases. No shared/production namespace
has been created or provisioned by this work; its external existence is not checked.

| Field | Stored type/rule |
|---|---|
| _id | Canonical lower-case ObjectId hex string for the actor |
| version | BSON long; atomic increment; reject wrong type, negative or exhausted value |
| createdAt / updatedAt | BSON dates, coordination metadata only |

There is no TTL: this is not an expiring Redis lock, billing timer or lease.
String/ObjectId forms of one actor share a key. No metadata is added to legacy
user/coupon/offer documents or responses. The built-in _id uniqueness supplies
identity; there is no new secondary-index DDL/startup migration in this patch.

**Before enabling writers:** review/provision this namespace and its unsharded
unique identity, permissions, backup/retention treatment and complete Java writer
ownership. There is no approval to create it on shared/production data here.
Runtime upserts are metadata writes, so default-OFF gates must remain OFF until
that preflight and financial/ownership review are completed. This is not a new
public configuration/URI override or permission to share the test database.

## Tests and evidence boundaries

| Check | Current evidence |
|---|---|
| Original four-case red baseline |4 failures,0 errors/skips |
| Real-server control with original writer files |4 failures,0 errors/skips |
| R2 focused default |215 passed, including six real guard/annotation cases |
| R2 native coordination |10 passed; actual transaction/fence/rollback behavior |
| R3 native all |67 passed twice;0 failures/errors/skips in each run |
| R4 focused default with HTTP fixtures |288 passed; original assertions retained |
| Final R4 full default |14,510 passed / 451 suites;0 failures/errors/skips/stale; completed16:05:41 IST |
| Final R4 package |BUILD SUCCESS16:06:12 IST; artifact and application-entry comparison verified |
| Delivery |22 code/test/tool/guide paths;25 originals backed up;all1,221 scoped inputs identical |

Ten new native cases cover the three failure rollbacks, consume/manual
interleaving with explicit retry, canonical actor identity, bad/exhausted counter
rejection, metadata/business rollback, separate-user progress, actual reward/
cancellation/settlement participation and impression/stale/internal-consume use.
Bonus wallet/ledger and settlement/replay outcomes are checked with real stores.
The reward session-extension collaborator is mocked, as are Redis locks and
external transports. The internal consume test does not enable usage at booking.
Direct reward/store fixtures do not certify upstream coupon eligibility or
actual provider order/payment validation.

The reviewed allowlist contains67 distinct methods out of389 written native
business methods:37 payment, five cancellation, five other offer, ten source
consume and ten coordination. **322 remain unexecuted.** Repeating67 does not
mean134 distinct cases. Twenty-one owned-process guards are counted separately;
six new default guard cases belong to the default suite, not native coverage.

Existing source-query unit and synthetic-storage HTTP fixtures explicitly stub ONLY the new coordination
dependency; all their previous assertions remain. Those stubs are not transaction
proof. Real guard tests are un-stubbed. Native tests use actual Spring transaction
proxies, correct database bindings and owned single-member Windows MongoDB8.0.38.
This is not native Redis, Linux/Atlas HA, full HTTP/mobile E2E or100-user load proof.

### Failures found while strengthening the tests

The first repaired native run passed8/9. A test spy had cached a raw collection
before the transaction, allowing that test hook to bypass Spring's ClientSession.
The repair uses real Mongo validators and acquires decorated delegates inside the
active transaction. Source compiled-query tracing was corrected the same way.
No production logic changed between that R1 and R2 attempt.

The R2 all67 run exposed the overly broad rollback of the source410 outcome and
two old tests calling getActiveOffer directly without its new Spring proxy. R3
restores the source outcome and uses real proxies in those fixtures. No legacy
assertion is removed or replaced with a success-only check. Failed attempts are
retained as failures; cleanup alone never counts as a passing test result.

The first full default run completed14,510 tests but failed26 assertions in two
synthetic-storage HTTP fixture classes. Those reuse the source fixtures without
a native session. R4 explicitly declares the same coordination-dependency stub
on those two classes, retaining all JWT, role, JSON, query and response assertions.
Real guard/native tests are not stubbed. Only default test Java files change from
R3 to R4; an exact manifest comparison of every native-profile input (including
main, native sources, test resources, tools and pom) is required before reusing
the two R3 native67 passes. All757 native-profile inputs are identical; the only
excluded tree is default Java test source, which is not compiled by that profile.
Final full-default/package evidence comes from R4. The full-default XML receipt
also verifies zero stale reports from older runs.

The original package-delta expectation required six changed application entries
and failed when a seventh changed. That failed orchestration receipt is retained.
Independent javap inspection showed the extra Reward record has identical bytecode,
signatures and all verbose metadata except debug line numbers (and file/checksum
headers). The final verifier checks this explicitly; no application/test assertion
was removed to obtain the passing artifact review. Final application delta against
spec77: 914 entries, 906 unchanged, seven changed and one added fence class; none
removed. Actual local/prod YAML, test helpers and test-only dependencies are absent.

Package SHA256:
`DF4B600AB6F3A5F6ACD24D3DD1D757DF9E290F9A15F8C9C01670E13C428D36AC`.
Frozen/delivered scoped source SHA256 (1,221 inputs):
`0D3E7E6FFC7FFE8356C85BDC306E183878F2DA48BDD4E391BDACCA6CDD87F20E`.
Machine receipt: `audit-20261112/discount-fence-verification-20261118.json`.

## Remaining release gates

- Admin/influencer policy edits and eligibility quotes created outside the
  protected transaction. Per-user writer coordination is NOT global policy serializability.
- Node writers do not honor this namespace. Mixed Node/Java ownership and a
  piecemeal write cutover are not certified by this patch.
- Dirty/missing-phone identity, actor/rule authorization, account/privacy,
  real order uniqueness and legacy invoice-counter authority review.
- 322 native business methods, real Redis/billing-clock/lease behavior, actual
  TEST providers and full Node/Java HTTP/socket/mobile contract journeys.
- Unknown commits/failover,100-user load/soak, backup restore, canary/cutover and
  human financial/release sign-off. No production activation is performed.

## Rerun and rollback

Use `OWNED_MONGO_QA.md`: coordination10, activation4 or all67, exact reviewed
methods only. From the Java project root, these are the rerun commands (use fresh
output/log names for each evidence run):

```powershell
./tools/run-owned-mongo-qa.ps1 -Group coordination -Offline `
  -BuildDirectory "$env:USERPROFILE/vedicmeet-build/runs/qa-discount-local" `
  -LogFile "$env:USERPROFILE/vedicmeet-build/runs/discount-local-native.log"
./tools/run-consultation-qa.ps1 -Offline `
  -BuildDirectory "$env:USERPROFILE/vedicmeet-build/runs/qa-discount-local" `
  -LogFile "$env:USERPROFILE/vedicmeet-build/runs/discount-local-default.log"
```

Use JDK17 and the pinned portable dependencies under USERPROFILE:
vedicmeet-build/tools/mongodb-8.0.38/bin/mongod.exe,
vedicmeet-build/apache-maven-3.9.16/bin/mvn.cmd and vedicmeet-build/repo.
The guide records binary hashes, signature checks and exact group selection.
Run default guard/source fixtures with `-Test` if needed; omit it for the complete
default suite. Use fresh qa-* output/log paths
under USERPROFILE/vedicmeet-build/runs and the pinned portable Mongo binary,
Maven and offline cache documented in the guide. The full unselected datastore
profile still requires Docker and must not be invoked while Docker stays stopped.

No actual secrets, production URI, real provider, existing local server or Git
branch/index/history/configuration is used/changed. Twenty-two Java code/test/tool/
guide paths were delivered at16:13:05 IST after full frozen verification;25
originals (including six tracking documents) were backed up and hash-checked at
`C:/Users/tiwaris5/vedicmeet-build/delivery-backups/discount-fence-20261118-699f6489b3`.
The delivery receipt is `C:/Users/tiwaris5/vedicmeet-build/runs/discount-fence-delivery-20261118.json`.
Final machine evidence includes all delivered, backup and tracking-document hashes.
All eight attempted owned Mongo children stopped; Docker stayed stopped.
Restore only backed-up paths after checking for later user edits; no
worktree reset or unrelated deletion. Do not delete live coordination metadata
during concurrent writes. Keep production routing and gates unchanged.

No post-enable operational rollback is certified here. Before any future live
cutover, approve a cohort-wide write/worker freeze and reconcile transaction,
wallet/ledger/outbox and uncertain-commit states before assigning ownership back
to either implementation. A file restore alone is NOT a financial data rollback.
Do not blindly replay money operations or delete fence metadata to clear errors.
That operational/recovery runbook remains a release gate, not an action taken here.
