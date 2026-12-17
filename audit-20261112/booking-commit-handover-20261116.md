# Booking commit safety and Node token normalization — 16 November 2026

## What was wrong

The mobile booking entry took two-minute user/consultant leases before calling
the chat server. Its Mongo commit method received neither token. If the request
paused long enough for a lease to expire/reassign,it could still insert a
waitlist and queue call work. An active-waitlist read followed by insert,even in
separate snapshot transactions,does not serialize requests writing different
rows. Also,the source and Java omitted partially_accepted from booking's active
user/queue checks despite using that call state.

Pinned Node `/book` token cleanup separately exposed two Java mismatches:incoming
non-string values became token strings,and invalid/duplicate stored arrays could
be left dirty. Invalid push tokens can affect incoming-call reachability;do not
equate a successful wallet/booking write with a reachable phone.

Source is cached Node origin/production735a12d3fe1001453d4e97cc58448fa77a7cd2f1,
not a fetched/deployed-SHA claim. User app cached production calls
`src/utils/controller/sessions.js:9` -> `/user/session/book`;Node dual-mounts at
`/api/user/session/book` and `/api/v1/user/session/book`. Java retains
`/v2/user/session/book` and `/v2/v1/user/session/book`.

## End-to-end flow and changes

Mobile booking -> existing auth/global route gate -> SessionBookingSafetyGuard
-> original user/consultant lease acquisition -> current parties/pricing/FCM/form
-> private input+lease authority captured BEFORE chat HTTP -> chat thread creation
outside Mongo transaction -> proxied persist -> write-fence BOTH original live
leases in the SAME Mongo transaction -> current account/block/active queue checks
and bound input comparison -> scheduled slot/wallet/ledger if applicable -> waitlist
and call/post-booking outbox -> existing form feed/retry -> safe response.

The existing CALL_INITIATE -> call validation -> private opening preparation ->
CALL_OPEN_RECOVERY -> app/Exotel delivery path is wired in the current Java code.
The old staged-preparation wording is historical,not a reason to reconnect HELD
jobs. This increment changes neither opening/acceptance nor Redis billing clocks.

- BookingCommitAuthority binds original parties,keys/tokens,wallet/subscription,
  consultant rate/share/live/end-permission/boost fields. It is server-only and
  ephemeral;tokens do not enter waitlist/response/logs. Its string representation
  is redacted. Accessors copy the bound scalar documents.
- MongoSessionBookingStore.persist requires actual Spring transaction state plus
  the matching Mongo factory resource;both matching unexpired claim rows are
  written before waitlist/financial/outbox effects. Reclaim/release races now
  contend on the SAME database documents. Exactly-at-expiry is no longer valid.
  Freshness is checked at the transaction's claim-write step;this is not a wall-
  clock interrupt that can cancel an in-flight transaction. Later claim takeover
  contends with those writes until the transaction resolves.
- Fresh active/nondeleted user and approved active/nondeleted consultant,block
  relationship and active waitlist are checked inside the commit. Changed bound
  wallet/rate/live inputs require retry,not an undisclosed new price/duration.
  Unrelated FCM/profile display changes do not invalidate this financial binding.
  These are transaction-snapshot checks,not an ordinary-call wallet reservation.
  A later/overlapping spend still relies on the existing initiation/settlement
  balance guards. Scheduled booking retains its actual guarded wallet debit.
- partially_accepted is now active for user duplication and consultant queue
  readiness. This is an EXPLICIT protected difference from Node's incomplete
  status arrays;normal legacy success/error envelopes are unchanged.
- Known aborted Mongo transactions may retry at most five total attempts with
  the SAME waitlist ID,authority and outbox IDs. Unknown commit outcome returns
  BOOKING_COMMIT_OUTCOME_UNKNOWN and is not blindly replayed or treated as success.
  Both token-scoped release attempts run;cleanup failure cannot hide a committed
  booking or the original error. Original lease expiry remains effective.
- Token cleanup now follows Node's string-only/nonblank/deduplicate/newest-last/
  latest-three outcome,including JavaScript trim whitespace and preservation of
  valid token bytes. No-change normalization may avoid Node's redundant DB write.

Pricing formulas,offer/coupon snapshot and completion-time consumption,scheduled
debit/refund rules,order-number format and public booking payload remain unchanged.
No offer usage is consumed at booking. No blanket positive-wallet rule was added
to consultation settlement;the existing overdraft behavior is a separate concern.

## Framework transaction evidence versus real database proof

MongoBookingTransactionBindingTest uses the ACTUAL current Spring MongoTemplate,
MongoTransactionManager,SimpleMongoClientDatabaseFactory and annotation proxy over
mocked driver ports. It verifies the same ClientSession reaches native find,
update,insert,countDocuments,findOneAndUpdate and delete inside a transaction,
commit/abort calls and cleanup. A collection obtained BEFORE transaction entry
does NOT magically join it;do not cache native collections outside money roots.

This distinguishes ordinary transaction-bound getCollection use from the native
escape hatch on a manually session-scoped template. The inspected dependency is
Spring Data MongoDB4.3.4. [Versioned framework implementation](https://github.com/spring-projects/spring-data-mongodb/blob/4.3.4/spring-data-mongodb/src/main/java/org/springframework/data/mongodb/core/MongoDatabaseFactorySupport.java)
explains its session-aware factory proxies. Local bytecode and five real-Spring/
mock-driver tests independently verify the used path. They do NOT prove server
rollback,write conflicts,replication or performance. Docker Mongo/Redis tests remain
the required native evidence,not optional tests to skip or replace with H2.

## Gates and handoff

All defaults remainOFF/blank. SESSION_BOOKING_ENABLED now also requires separate
SESSION_BOOKING_REVIEW_APPROVED,global MIGRATION_WRITES_ENABLED and exact
VEDICMEET_OWNERSHIP_CALL=java at service admission/startup. Existing controller
checks still require outbox/chat readiness and,for instant calls,call/socket/timer
execution. Setting flags is not human approval or proof of exclusive ownership.

Enabled startup verifies existing users,consultants,user-consultant relationships,
waitlists,slots,ledger,outbox and java_booking_claims namespaces. No auto-DDL.
No TTL index is allowed on that shared claim collection:it also contains durable
fixed-session/query idempotency records,not just short user/consultant leases.
Review existing TTL/cleanup policies before TEST activation;do not delete records
or disable payment/wallet recovery as a shortcut. No production DDL was run.

Drain ALL old Java and overlapping Node booking/call writers before deployment
handoff. Node does not understand the new private commit protocol. Rollback stops
new bookings,lets sent/committed call work reconcile under its compatible owner,
resolves unknown outcomes/opening balances,then drains and transfers ONE whole-
consultation owner. It is not safe to route every other request to another stack.
Never bulk-promote HELD opening work or blindly repeat uncertain bookings/dials.

## Remaining limits — not hidden completion claims

External chat thread creation and FCM normalization precede the booking transaction
as in the source. A rejected/stale/uncertain request can leave a thread or token
cleanup;no provider deletion or compensation was invented. Chat intake feed still
uses the existing post-commit attempt/retry path;a process-loss window there needs
a separate durable-delivery review. No exactly-once chat/provider delivery claim.

This fixes `/book` commit authority,not every other waitlist writer's race. The
legacy count-based monthly order-number generator still needs its own uniqueness/
cutover review. Native unauthenticated notification receipt/decline ingress still
requires coordinated mobile proof propagation;it was NOT copied as an unsafe
public cancellation endpoint. OTA/aliases/operational helpers and the remaining
full-scope review are not certified by these tests.

Real Mongo/Redis execution,query/index plans,actual Node-versus-Java server/mobile
comparison,TEST chat/FCM/APNs/Exotel delivery,load/soak/failover and human financial/
release review remain mandatory. No Node/mobile/payment-service/Git state,
production data,secret file or live setting was changed. Full migration NO-GO.

## Verification

First focused run:70passed,0failures/errors/skips,20:55:23 IST. Actual-Spring/
mock-driver session-binding run:5passed,21:02:58 IST. The combined focus
subsequently passed93cases,0failures/errors/skips,21:06:52 IST.
Final CLEAN: **10,894 passed, zero failures/errors/skips,385 suites**; BUILD SUCCESS,
3m45s,21:11:43 IST16November2026. Compiled565main/397default-test Java files in
`C:/Users/tiwaris5/vedicmeet-build/runs/qa-booking-commit-final-20261116`.
Log:`audit-20261112/maven-booking-commit-final-20261116.log`. No source/config/
resource/fixture/tool edits after clean began21:07:57 IST.

86 new default cases:20authority,20commit/fault,16gate/retention/cleanup,
5actual-Spring/mock-driver binding and25actual extracted-Node FCM outcomes.
The separate282-method datastore class compiled, but Docker setup failed BEFORE
any method:0methods executed,1setup error,0skips,25.411s,21:15:03 IST. Log:
`audit-20261112/maven-booking-commit-datastore-20261116.log`. Twelve new native
cases cover shared-claim conflicts,lease replacement/deadline,partial status,
stale input and scheduled/outbox rollback; NONE executed. A strengthened existing
scheduled-booking rollback test now proves it reached the injected outbox failure,
not an earlier guard. No production/shared DB fallback was used.

Current static inventory:747Java mappings/785Node declarations,415immutable Node
files,69/69consultation presence. This is not a functional-parity percentage.
Four legacy repositories' tracked/staged diff--quiet checks returned0;no Git write.
Current verification-summary.json records actual reports and NOT_CERTIFIED.

The user's explicit scheduled-cancellation decision remains ONE atomic refund of
booked minutes times stored session price. Wallet/ledger/terminal receipt/required
outbox are a single transaction; duplicate intent cannot repeat the credit. This
increment does not expand that authority to store refunds, historical repair or
automatic reversal after late carrier evidence. Native refund/rollback evidence
remains part of the blocked datastore gate; execution defaults remain OFF.
An independent document reader correctly distinguished the protected differences,
exact ownership/retention gates and framework-versus-database proof;no actionable
ambiguity was found. That was document reader testing,not human code/finance or
production release approval.
