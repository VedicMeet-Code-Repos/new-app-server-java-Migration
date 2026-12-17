# Durable booking intake delivery — 16 November 2026

## Confirmed flow and defects

User app booking -> dual `/user/session/book` aliases -> SessionBookingService ->
MongoSessionBookingStore transaction -> durable intake job -> existing call outbox
worker -> BookingIntegrationService -> BookingChatFormDeliveryService -> chat
`/chats/feed-first-message-form` -> one HTML message in the original chat thread.
Call opening, Redis billing timers, settlement and notifications retain their own
existing paths. This increment neither changes the approved scheduled refund nor
transfers production ownership.

Cached app-server production is735a12d3fe1001453d4e97cc58448fa77a7cd2f1;
cached chat-server production is367678b2e047a1d0904be65c30fba18e535ae3c4.
No fetch/deployed-SHA assertion. Node app destructures the intake from booking
controls, forwards the RAW form to chat, and separately enriches waitlist
`request_form.phoneNumber` from the account. Java previously forwarded the
enriched form, including that server phone, and only enqueued a retry AFTER a
failed inline POST. A process stop after booking commit could erase delivery.

Actual chat source allocates a sequence and SAVES A NEW MESSAGE for EVERY POST;
it has no idempotency key. A save can succeed while its acknowledgement is lost.
Neither timeout nor `success:false` proves no write. Therefore a generic retrying
outbox alone is not a correct fix for this append operation.

## Protocol and protected differences

BookingCommitAuthority now defensively captures the raw form before external
thread creation. The Mongo booking transaction inserts the waitlist and stages
version1 BOOKING_CHAT_FORM with exact waitlist/actors/thread/form/hash alongside
scheduled debit/slot/ledger and existing call/post-processing jobs. No inline
unrecorded form POST or separate after-commit enqueue remains.

The consumer checks feature/review/global-write/exact-call-owner gates, the
CURRENT claim, version, exact job ID, thread/actors/native intake and its hash.
It rejects old unversioned retry jobs for review, not guessed replay. It must run
OUTSIDE database transactions so its pre-send DISPATCHING marker is durable.
An atomic missing-marker CAS fenced to the original claim and payload precedes
HTTP. Concurrent/stale consumers cannot authorize another POST. Only exact
`success:true` with a valid message ObjectId records ACKED. The duplicate form
snapshot is removed after ACK, while hash/thread/message/dispatch evidence stays.
A restart after ACK returns without another append. Failed/uncertain dispatch or
ACK persistence is retained as review; there is no automatic reset or repost.

This is NOT exactly-once remote delivery. A stop after recording DISPATCHING but
before sending is also uncertain and can require manual review even if no message
was sent. Automatic safe resend requires a coordinated idempotency/read-receipt
contract in chat-server, which has NOT been modified. No invented chat deletion,
direct chat-collection write, message lookup by identical HTML, or fake delivery
success is used. Legacy Node, chat, mobiles and Git state remain untouched.

Delivery is now eventual rather than inline. The existing call-initiation path is
independent; intake may arrive after ringing/joining. Node's prior inline ordering
and actual mobile observation need TEST comparison/product review before release.
This increment does not claim that independent call/intake sequencing is resolved.

## Activation, privacy and rollback

New BOOKING_CHAT_FORM_DELIVERY_ENABLED defaultsfalse and QA forcesOFF. Delivery
also requires SESSION_BOOKING_REVIEW_APPROVED, MIGRATION_WRITES_ENABLED and exact
VEDICMEET_OWNERSHIP_CALL=java. New booking admission requires the delivery flag;
SESSION_BOOKING_ENABLED may beOFF while previously committed intake drains under
the compatible owner. Paused delivery defers claimed work without spending attempts.

Startup verification runs whenever BOOKING_CHAT_FORM_DELIVERY_ENABLED=true,
even with booking admission OFF. It requires its review/global-write/exact-owner
gates and verifies chat configuration plus existing waitlists/outbox and
rejects any TTL on the shared outbox; no auto-DDL. Raw forms are personal data:
restrict DB/log access and approve retention for unresolved work. ACK removes the
duplicate raw snapshot, not the authoritative waitlist intake or financial records.
Worker diagnostics retain fixed codes/class names only, not provider/form bodies.

Rollback order: stop booking admission on EVERY replica; drain old/overlapping
Java/Node writers; keep version1 delivery enabled with review/global writes and
EXACT call owner=java; reconcile pending/uncertain intake and other call work;
only then disable the compatible consumer and transfer whole-consultation ownership.
Never run the old blanket-retry form consumer on these jobs, clear markers, replay
FAILED jobs blindly, or infer absence of a message from an HTTP failure. Review
needs exact waitlist/thread/dispatch/hash/message evidence; a human/approved tool
must resolve uncertainty under a separately reviewed procedure. No generic
REVIEW-resolution tool is approved here. Merely reading/reviewing a record is NOT
permission to clear markers, resubmit, or mark success; exact positive delivery or
proven absence plus an approved recovery contract is still needed. This unresolved
operator/receiver contract is a release gate, not an invitation to direct DB edits.

## Verification status

Final CLEAN **10,956 passed,0failures/errors/skips,387suites**; BUILD SUCCESS,
3m26s,21:39:58 IST16November2026.566main/399default-test Java files compiled in
`C:/Users/tiwaris5/vedicmeet-build/runs/qa-booking-intake-final-20261116`.
Log:`audit-20261112/maven-booking-intake-final-20261116.log`. No source/config/
resource/fixture/tool edits after clean began21:36:31 IST.

62new default cases:45delivery/fault/binding/concurrency/loopback,10source/staging,
4worker,2defer-fence,1admission. Eight dynamic raw-form comparisons execute pinned
Node destructuring. Eight chat-handler observations use synthetic Message/sequence/
numerology ports, not native saves or actual numerology. Four cases exercise real
Java HTTP against a synthetic loopback receiver, not a running Node server.
Malformed responses,HTTP500,success:false,unknown ACK,lease replacement,recovery
after ACK and concurrent claim snapshots are covered.

The289-method native Mongo/Redis class compiled, but Docker failed BEFORE methods:
0executed,1setup error,0skips,20.133s,21:40:44 IST. Log:
`audit-20261112/maven-booking-intake-datastore-20261116.log`. Seven added native
cases UNEXECUTED: durable staging,scheduled financial rollback,ACK recovery,
uncertain dispatch,lease replacement,concurrent consumers,paused retry budget.
No shared/production fallback. Static747Java/785Node/415immutable files/69of69
consultation presence is not parity. Five legacy repos' tracked/staged checks0;
no Git writes. All defaultsOFF; production untouched. Current verification JSON
records actual results and NOT_CERTIFIED. Real Node/Java/mobile/providers,Mongo/
Redis,load/soak/restore and human release approval remain required. Full NO-GO.

The first focused run had152cases and exposed one malformed-dispatch-receipt
acceptance failure. Implementation now requires a canonical UUID; the test was
not weakened. Follow-up172cases passed21:34:14 IST,1m10s,0fail/errors/skips, before
the final actor-binding/concurrent-consumer additions. The native preflight class
compiled, then failed Docker setup21:35:59 IST; no native method ran. The final
clean/datastore evidence above supersedes these intermediate results.

The doc-coauthoring reader check correctly distinguished all six proof/rollback
questions. Its findings clarified activation with admission OFF, exact ownership
during drain, and that manual review is NOT permission to clear/repost/mark success.
This is a document readability check, not human code, finance or release sign-off.

## Repeat locally without production access

From the Java project in PowerShell, with JDK17 and the existing isolated Maven
cache/tool installation (or supply the runner's Maven/repository arguments):

```powershell
.\tools\run-consultation-qa.ps1 -Offline -Clean -BuildDirectory "$env:USERPROFILE\vedicmeet-build\runs\qa-booking-intake-repeat"
.\tools\run-consultation-qa.ps1 -Offline -Datastores -BuildDirectory "$env:USERPROFILE\vedicmeet-build\runs\qa-booking-intake-repeat"
```

The second command needs a working LOCAL Docker engine; it must fail rather than
silently skip if unavailable. The runner isolates variables, never imports local
`.env`, and forces provider/execution flags OFF. Do not substitute shared Atlas,
production Redis, real payment/notification accounts, or H2 for Mongo evidence.

For disabled local startup only, provide isolated Mongo replica-set/Redis on
127.0.0.1:37017/16379, then use `.\tools\run-consultation-qa.ps1 -Offline -SmokeStart`.
It binds the app to127.0.0.1:18081 and keeps execution/providers OFF. This startup
command is guidance, NOT a claim that it was run here. Stop it before editing
source. Do not enable ownership or delivery simply because local startup works.
