# Booking intake-before-call ordering — 16 November 2026

## Source behavior, not an assumed success rule

Cached Node production735a12d3fe1001453d4e97cc58448fa77a7cd2f1,
`rest-apis/modules/user/session.js` awaits the intake POST before responding and
before its detached call-initiation branch. It does NOT test _firstMessageResponse.
Thus a fulfilled HTTP request with `success:false`, an empty/non-object body or
unparseable text can still proceed. A transport/non2xx rejection does not reach
that continuation. This observation does not claim the entire handler is correct;
the known stale-decision/queue races remain protected differences in Java.

The previous Java increment durably staged form delivery but independent call
initiation could overtake it. Waiting specifically for a saved-message ACK would
overcorrect Node: a business-error body would block a call that Node allows.

## Implemented ordering authority

App /book -> atomic waitlist/intake/call/post jobs -> intake consumer -> durable
dispatch marker -> chat HTTP -> durable HTTP-return proof -> call lifecycle guard
-> opening preparation transaction with receipt write fence -> opening admission
transaction with repeated proof/write fence -> existing Redis/ring/provider path.
The form's separate ACK/review state remains independent from the HTTP-order proof.

ChatServerClient changes only intake POST parsing: successful HTTP with a non-map,
empty or malformed body returns an empty map, matching Node's ignored response.
Other methods remain strict. Non2xx/transport failure still throws. The intake
consumer records `httpReturned=true` and its timestamp, bound to the SAME private
dispatch/thread/actors/hash, before ACK validation. Only a valid saved message ID
means ACKED. A false body may therefore release calls AND leave intake in review.
This is source behavior, NOT fake delivery success or permission to resend it.

BookingIntakeOrder checks form/call/post job identity, Java owner, original native
waitlist/actors/thread, source form hash/version, canonical dispatch and time proof.
Exact prior spec58 ACK is accepted without inventing new fields. Missing form work
alongside related booking jobs, corrupt evidence, changed actors/owner or unproven
terminal work require review. No related booking work at all means another origin
retains its existing protocol; this is not universal proof for every intake source.
New bookings additionally insert a durable origin receipt in java_booking_claims
IN the booking transaction. It holds binding/hash metadata, not a raw form/phone,
lease token or expiry. New form work requires it; losing all outbox jobs while
retaining the origin fails closed. Older receipts still undergo form/job checks.
If neither origin nor jobs exists, no Java booking origin is proven; that is NOT
certification of every historical/non-booking flow. Deleting both is unauthorized.

| Evidence | Call ordering | Saved-form claim |
|---|---|---|
| Pending, no return proof, below wait threshold | Defer | Not proven |
| Returned HTTP, body success:false or unusable | May continue under other guards | Review, NOT ACKED |
| Transport/unknown outcome, no return proof | Block for review | Not proven; never blindly resend |
| Exact current or compatible prior saved-message ACK | May continue under other guards | ACKED |
| Missing/corrupt registered booking work | Block for review | Not inferred from absence |

All CallLifecycleService origins check before party/reachability effects. Direct
opening preparation and admission repeat it inside their Mongo transactions and
write-fence the EXACT intake payload/receipt. A stale read is not authority for a
new call. The parent claim/opening work cannot commit if that fence fails. Existing
opening/terminal idempotency, prices and refunds remain unchanged.

Pending intake defers every affected outbox job by at most2seconds, keeping its
claim fence and undoing the claim's attempt increment. At/after120seconds from
ORIGINAL intake creation, reevaluated pending work becomes eligible for review;
this is a threshold, NOT an instantaneous scheduler deadline. No infinite
wait, automatic cancellation/refund or financial repair. This is an operational
bound requiring TEST/SLO review, not a source product timeout or capacity claim.
A later valid HTTP-return receipt may release a later legitimate initiation under
the SAME original binding; expiration itself neither cancels the booking nor
authorizes another form POST. Polling/pauses can delay observation of the threshold.
Late deferral timestamps are clamped briefly forward, then evidence is rechecked.
Next-user timer deferral changes only its pending/retry metadata; original dueAt,
generation,revision and Redis billing keys are NOT rewritten.

## Safety, compatibility and remaining limits

All existing booking/delivery/review/global-write/exact-call-owner and runtime
execution defaults remain OFF/blank. There is no opt-out of the new barrier once
these paths run. Namespaces and shared claim/outbox retention need existing review;
no production DDL, credentials, providers or data were used. No Node/chat/mobile/
payment-service/Git state changed. Approved single scheduled-user refund unchanged.

This fixes form-HTTP-before-initiation, not the full synchronous booking response
timing: Java still returns a committed booking before eventual intake delivery,
where Node awaits first. Actual mobile presentation/latency and TEST comparison
remain release gates. Other origins without booking jobs retain separate protocols.
No receiver idempotency or exactly-once external save is claimed. Unknown append
or missing HTTP proof requires approved receiver/operator reconciliation, not
resetting markers, replaying messages or guessing that a timeout means no save.

Rollback: stop admission on EVERY replica; retain the compatible intake/call
consumers and exact Java ownership while pending/unknown work is reconciled;
drain all overlapping Node/old Java writers; only then disable compatible recovery
and transfer ONE whole-consultation owner. Older code can bypass ordering or
blindly replay new receipts, so per-request mixed-owner rollback is unsafe.

## Verification

Final CLEAN **11,031 passed,0failures/errors/skips,390suites**, BUILD SUCCESS,
3m44s,22:10:47 IST16November2026;567main/402default-test Java files compiled.
No source/config/resource/fixture/tool edits after clean began22:06:59 IST.
Evidence:`audit-20261112/maven-intake-order-final-20261116.log`, isolated build
`C:/Users/tiwaris5/vedicmeet-build/runs/qa-intake-order-final-20261116`.

75added local cases:55order/binding/origin/fence policy,11actual extracted-Node
await observations versus real Java/synthetic-loopback HTTP+lifecycle,7worker/
timer,1drain-retention,1malformed-cleanup. Earlier focused runs passed413,420
and499cases; the last was22:03:50 IST before final retention/cleanup/late-proof
checks, which passed in the clean suite. Source observations cover only the await
fragment over a controlled Axios promise, not a running complete Node handler.
Modeled Mongo/fake driver ports and loopback HTTP are not native rollback, provider
delivery or capacity evidence. The socket-drop case observed one wire append;
this is not an exactly-once transport guarantee for every failure mode.

The separate298-method Mongo/Redis class compiled; Docker setup failed BEFORE
any method:0executed,1setup error,0skips,30.805s,22:11:40 IST. Log:
`audit-20261112/maven-intake-order-datastore-20261116.log`. Nine added native cases
remain UNEXECUTED: pending/opening guard, false-body release, unknown transport,
transaction rollback of receipt/parent/fences, missing jobs, legacy ACK, admission
recheck, wait threshold and loss of all outbox work with retained origin. No shared
or production DB fallback. Current verification-summary.json records actual results.
Five legacy repos' tracked/staged diff checks0; no Git writes. Static747Java/
785Node/415immutable files/69of69consultation presence is not functional parity.

The documentation reader correctly distinguished all seven proof/rollback questions.
Its findings drove durable origin protection and clarified review states, threshold
eligibility, late receipts and financial approval scope. That was documentation
reader testing, not human code/finance or production sign-off.

The full migration remains NOT_CERTIFIED. Real Mongo/Redis/Node/mobile/providers,
100-user load/soak, restore/ownership cutover and human financial/release review
are still required. Do not replace Mongo evidence with H2 or production traffic.

Financial baseline: the user's explicit single scheduled-user-cancellation refund
approval is recorded in MIGRATION_SPEC section23. This increment adds nonfinancial
origin/order fences, not another refund/reversal or changed pricing formula. Full
financial/ledger/rollback sign-off is still required. For uncertain intake,
release/operations and the chat owner must establish exact dispatch/message proof
under a reviewed recovery procedure. No automatic redispatch or generic resolution
tool is approved; merely reading a record does not permit marking it delivered.

## Next runtime traversal findings — not fixed by this increment

The current Java chain exposes two concrete mode-boundary mismatches to audit next:
CallContinuationService passes `session` to initiate a pending scheduled session;
MongoCallGuardStore forwards it unchanged, but CallOpeningPreparationStore.Request
accepts only chat/audio/video. Separately, Exotel audio booking stores mode=chat with
requestedMode=audio; the opener forwards audio but requires exact stored-mode equality.
Both can reject an otherwise reachable opening. They are current Java-path evidence,
not yet a completed Node-normalization/rejoin policy audit. Do not infer PSTN or
scheduled end-to-end parity from mocked lifecycle tests. They remain required work
alongside synchronous response timing, other origins and real dependency proof.

## Reproduce safely

From the Java project in PowerShell, with JDK17 and the isolated Maven installation/
cache available to the existing runner:

```powershell
.\tools\run-consultation-qa.ps1 -Offline -Clean -BuildDirectory "$env:USERPROFILE\vedicmeet-build\runs\qa-intake-order-repeat"
.\tools\run-consultation-qa.ps1 -Offline -Datastores -BuildDirectory "$env:USERPROFILE\vedicmeet-build\runs\qa-intake-order-repeat"
```

The second command needs LOCAL Docker and must fail rather than silently skip when
unavailable. Do not import `.env`, substitute shared Atlas/Redis or use real OTP/
payment/notification accounts. The runner forces execution/provider flags OFF.
Disabled local startup guidance remains the prior booking-intake handover: isolated
Mongo replica set/Redis on127.0.0.1:37017/16379, then the runner's `-SmokeStart`,
binding127.0.0.1:18081. Startup was not executed in this increment and does not prove
flow ownership, real delivery or release readiness. Review the current handover
and unresolved mode paths before enabling ANY Java consultation ownership.
