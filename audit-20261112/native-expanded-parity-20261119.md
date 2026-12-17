# Spec81 — checkout repairs and expanded MongoDB verification

Status: **local increment verified; full migration NOT_CERTIFIED / NO-GO**.
Docker stayed stopped. Guarded shared-project delivery is recorded separately.
This report distinguishes application defects,fixture errors and unavailable
dependency coverage. A native-method ratio is not application functional parity.

## Source and end-to-end boundary

Cached Node production ref:735a12d3fe1001453d4e97cc58448fa77a7cd2f1.
Cached user app ref:a70b65fdb6ed8dd92293e4b95bc3da6326443c9b.
Both refs were checked locally on19 November;no fresh-fetch or deployed-SHA claim.
Node's current /v1/ecommerce mount is present,unlike the historical July snapshot.

App checkout calls the ecommerce route,then cart/checkout/payment services and
Mongo intent,order,receipt,coupon and outbox stores. Node confirmOnlinePayment
returns an existing linked order before re-verification (ecommerce.js:1643-1650).
Java must preserve that replay outcome while retaining its reviewed transactional
ownership and payment-purpose safeguards. Provider creation/status checks stay
outside retryable Mongo transactions. Workers,Redis clocks,sockets,push and media
delivery follow other paths and are not made real by the fixtures in this pass.

## Confirmed application defects and verified repair

| Finding | Evidence before repair | Change |
|---|---|---|
| Completed payment rejects its own replay | R1 Razorpay duplicate and competing confirmation fail after cleanup;two positive cases in a six-case old-code regression set fail | OnlineStore keeps a minimal completedGatewayOrderId in its private command before deleting SDK material;OnlinePlan accepts it only for matching successful states and linked order identities |
| Immediate abort retries exhaust before the winner commits | R1 COD same-cart race exposes Mongo112;after replay repair,R2 online confirmation exposes the same contention problem | COD and online service retry loops yield with bounded jitter only after a known transaction abort;the five-attempt ceiling and unknown-commit prohibition remain |

The private pin is written in java_ecommerce_payment_commands in the same Mongo
transaction as the linked order and receipt. It contains no SDK token or secret.
Active commands still require original provider-creation evidence;unlinked,
tampered or old completed commands without valid evidence remain review failures.
No public request can supply the private authority. No historical data repair or
new production namespace/index is performed. Public response shapes,money/GST/
coupon formulas and provider/migration ownership gates are unchanged.

The four application files are EcommerceOnlinePlan,EcommerceOnlineStore,
EcommerceCodService and EcommerceOnlineService. Retry pauses happen after the
transactional store call has rolled back,not inside it. Within one exhausted
five-attempt transaction loop,four pauses total between1125 and2250ms,excluding
Mongo execution;this is not a whole-request deadline across multiple operations.
Interruption preserves the original
failure. Ordinary failures,unrelated duplicate keys and unknown commits are not
replayed. This is not a latency or100-user capacity guarantee.

## Fixture and dependency corrections—not application bugs

- History HTTP setup mocked one principal object,but the real resolver creates
  an account-backed principal. The synthetic lookup is now role-aware and the
  test verifies canonical account IDs;all original response assertions remain.
- The catalog no-cart-creation scenario now arranges absence of its own empty
  cart collection,which the broad BeforeEach setup had pre-created. Its original
  no-creation assertion and zero-financial-write checks remain unchanged.
- Shipping setup's required readiness call is verified and cleared before the
  notice operation. The original no-provider-interaction assertion still covers
  the operation;application activation guards were not removed.
- The initial dependency review incorrectly allowed two timer methods. Actual
  execution showed claimTimerAndApply reads real Redis before the native fence.
  Both methods remain unchanged in the full suite and are explicitly excluded
  here. No Redis mock or weakened assertion makes them count as native proof.

Eleven other rollback tests now require actual Mongo validator121 provenance.
For bulk writes,all returned write errors must be121;an arbitrary runtime/bulk
exception is insufficient. The previous validator helper and state/ledger checks
remain. Ten default unit cases were added;no native business method was deleted.

## Exact coverage units

| Unit | Current meaning |
|---|---|
| Written native business methods |391 |
| Reviewed combined Mongo-only set |324=135 prior+189 additional;both full runs passed |
| Methods without valid required-environment proof |67 explicitly excluded;not green skips and not deleted |
| Focused native review group |17:the six non-Redis red scenarios plus11 strengthened rollback cases |
| Pure process/selection guards |23;separate from business coverage |
| Focused default cases |44;unit/mock-isolated,not44 datastore methods |
| Full default result |14,520 cases/451 suites passed;zero failures/errors/skips/stale reports;not native coverage |

The reviewed plan is native-expanded-selection-plan-20261119.json in the external
runs folder. It names Prior,New,Selected,Excluded and Review methods. The source
helper and partition guard pin the exact391-method partition. The parse-only AST
scan was a conservative triage aid,not a symbol-resolved safety proof. Its wrong
two-method classification and the original326/191 plan remain recorded. Both
excluded timer methods were attempted in R1 without valid Redis prerequisites;
those attempts do not count as verified native scenarios. The67-method remainder
means unverified with required dependencies,not necessarily never attempted.

## Verification ledger

| Attempt | Observed result |
|---|---|
| R1 guards |23 passed |
| R1 original additional191 |FAILED:3 failures,4 errors,0 skips;714.891 seconds;retained XML |
| Old-code binding regressions |6 executed:2 expected failures,0 errors,0 skips;application source unchanged |
| R2 unit / guards |42 /23 passed |
| R2 focused17 |FAILED:0 assertion failures,1 online WriteConflict error;other focused checks do not make the whole run green |
| R3 unit / guards |44 /23 passed |
| R3 native setup |FAILED in BeforeAll;one synthetic setup error,no business method ran |
| R4 focused unit / guards / native review |44 /23 /17 passed;zero failures,errors or skips |
| R4 first combined324 |324 passed;zero failures/errors/skips;564.803 seconds |
| R4 second combined324 |324 passed;zero failures/errors/skips;561.287 seconds |
| Full default |14,520 passed/451 suites;zero failures/errors/skips/stale reports;finished15:29:46 IST |
| Package |PASSED:914 application entries,910 unchanged,only four intended ecommerce classes changed;no added/removed application entries |
| Guarded delivery |11 tested input/guide paths transferred15:32:00 IST;17 originals backed up and hash-checked;all1,221 scoped inputs identical |

R3's failed setup overlaps Windows suspend/resume events. Its host-timing receipt
is retained;this is infrastructure correlation,not a new application-defect
claim. Final reruns must match R3's1,221 scoped inputs exactly. Frozen digest:
AF2C118D2CE2F5E4F2D2E1A6FDCD31C3654A9A8FCA9016C2CEABE1E890698177.
No driver timeout or business assertion is increased to obtain a pass.

R1's temporary system-idle request released when AC was lost. R2/R3 left ordinary
battery sleep/power policy untouched and used no idle request. R4 uses a temporary
AC-only system-idle request per stage,with a35-minute maximum,release on completion
or AC loss,and no display/away-mode/global power-plan or manual-sleep change.
Every attempt and owned-process cleanup must be accounted for before delivery.

## What is real—and what remains synthetic

Owned loopback Mongo8.0.38 executes actual BSON queries,validators,unique indexes
and Spring transactions in synthetic audit_* databases. Some fixtures exercise
MockMvc;the two retained spec80 wire fixtures use real loopback HTTP and Mongo.
Authentication/account/chat/provider/media/timer seams remain synthetic where
their fixture says so. Real Mongo persistence of a recording URL is not LiveKit
or S3 delivery proof. Provider signatures/statuses supplied by mocks do not prove
Razorpay,PhonePe,Paytm or Shiprocket integration. No shared Atlas/Redis is used.

## Rerun and handover requirements

Use JDK17,Maven3.9.16,the existing offline cache and pinned portable Mongo8.0.38.
OWNED_MONGO_QA.md documents dependency verification and safe qa-* build folders.
Current runner groups are review17,supplement189 and all324. The pure guard class
does not start Docker. The isolated local src/test default suite is separate
from the full Mongo-plus-Redis datastore profile;do not run the latter while
Docker is to remain stopped. Production secrets/profiles are never QA inputs.

PowerShell rerun sequence from the Java root,using a fresh log suffix and the
documented qa-* build directory (do not run commands concurrently in one build):

```powershell
$qaBase = "$env:USERPROFILE/vedicmeet-build"
$qaBuild = "$qaBase/runs/qa-native-local"
$qaStamp = Get-Date -Format yyyyMMdd-HHmmss
./tools/run-consultation-qa.ps1 -Datastores -Test OwnedMongoTestInstanceTest -Offline `
  -BuildDirectory $qaBuild -LogFile "$qaBase/runs/guards-$qaStamp.log"
./tools/run-owned-mongo-qa.ps1 -Group review -Offline `
  -BuildDirectory $qaBuild -LogFile "$qaBase/runs/review-$qaStamp.log"
./tools/run-owned-mongo-qa.ps1 -Group all -Offline `
  -BuildDirectory $qaBuild -LogFile "$qaBase/runs/all-first-$qaStamp.log"
./tools/run-owned-mongo-qa.ps1 -Group all -Offline `
  -BuildDirectory $qaBuild -LogFile "$qaBase/runs/all-second-$qaStamp.log"
./tools/run-consultation-qa.ps1 -Offline `
  -BuildDirectory $qaBuild -LogFile "$qaBase/runs/default-$qaStamp.log"
& "$qaBase/apache-maven-3.9.16/bin/mvn.cmd" -B -o `
  "-Dmaven.repo.local=$qaBase/repo" "-Dvedicmeet.build.directory=$qaBuild" `
  -DskipTests -l "$qaBase/runs/package-$qaStamp.log" package
if ($LASTEXITCODE -ne 0) { throw 'Package failed' }
```

Packaging skips re-execution of tests;it is not a substitute for the preceding
successful runs. The external r4 launcher also pins pre/post source hashes,exact
case names,fresh reports and owned-process cleanup. Its replay command is
`run-native-expanded-qa-r3-20261119.ps1 -Phase verification -Round r4` under
USERPROFILE/vedicmeet-build,but evidence paths are create-only and already used:
do not re-run against existing receipts or overwrite them. A new audit round
needs a new frozen manifest and uniquely named receipt paths.

This local checkpoint's collector,guarded transfer and finalizer are respectively
collect-native-expanded-evidence-r3-20261119.ps1,
deliver-native-expanded-20261119.ps1 and
finalize-native-expanded-evidence-20261119.ps1 in that same external folder,
each with -Round r4. These are one-time,baseline-pinned local audit scripts,not
portable deployment tools;never apply them blindly to drifted source or shared
data. Their receipts—not this document—record actual hashes and transfer results.

Both324-case runs and the full default suite passed. Packaged application entries
were reviewed:914 total,910 unchanged and only the four changed ecommerce classes.
No test helpers,actual local/prod YAML or test-only libraries shipped. The shared
source/docs matched baseline before transfer;originals were backed up,verified
paths transferred,and all1,221 scoped inputs matched the tested frozen digest.
Six tracking documents receive the current checkpoint separately:
MIGRATION_SPEC,AUDIT_REPORT,MIGRATION_STATUS,PARITY_SIGNOFF,OWNERSHIP_AND_FLAGS and
REMAINING. Candidate file rollback is not financial data recovery or live rollback.

Original backups are at USERPROFILE/vedicmeet-build/delivery-backups/
native-expanded-20261119-eb1c0eb48d;17 originals cover11 transferred paths plus
the six tracking documents. Restore only a reviewed exact path after checking
for later user changes;never bulk-overwrite or treat source rollback as a ledger
rollback. No runtime datastore was changed by delivery.

Package SHA256:43EFDB798BD70A8508B2BD0508EA7247BA9ED6A97B291A72934BBB6837D3ABE6.
Final terminal record:audit-20261112/native-expanded-verification-20261119.json;
it includes each source/backup hash,current tracking-doc hashes,power-request
release and all six owned-attempt cleanup results. The retained earlier red
reports are evidence of failures,not green coverage. Documentation reader checks
covered draft comprehension only,not independent code/security/release sign-off.

## Still required for the full objective

Real Redis clocks/workers and67 native methods;complete Node/Java HTTP/socket/
mobile/security contracts;actual TEST providers and media;shared namespace/index/
counter preflight;financial/privacy/admin/mixed-Node authority review;deployed-
version reconciliation;Atlas HA/unknown commits;100-user load/soak;backup restore;
canary/cutover and human financial/release sign-off. Full migration remains NO-GO.
