# Booking HTTP intake-response boundary —16 November2026

Status: locally implemented/verified; native and runtime parity unverified. Full NOT_CERTIFIED / NO-GO.
Source/spec: cached Node735a12d3, MIGRATION_SPEC section61.

The mobile request form and quick-connect await /user/session/book. Node commits
the booking and awaits chat HTTP before sending success, ignoring its body.
Pre-change Java committed durable intake but responded before the delivery consumer.

Implemented path: controller waits on the existing exact committed intake job. A foreground
claim is atomic, Java-owned, due and payload-bound; it cannot steal RUNNING work.
Existing delivery remains the only sender, with durable pre-send/HTTP-return/ACK
evidence. A success:false/unusable2xx body can permit booking success while form
save remains REVIEW. Rejected/unknown HTTP is not a booking-success response.

Waiting/transport stays outside Mongo booking transactions and released leases.
No new booking, wallet debit/refund, cancellation or timer on delivery failure.
Do not replay an uncertain append. Post-commit failure retains Node's HTTP200,
success=false,message=Internal server error,code500,error string structure, but
diagnostic text is redacted to CHAT_SERVER_CALL_FAILED (explicit security
difference). Pinned Node also disproved the old Java offlineHTTP400/null-data
golden: useHTTP200 with bodycode400,error=message and no data. That mapping and
the double-space message typo are corrected. The existing safer pre-insert
offline rejection remains; other pre-commit validation is unchanged.

Use a20s monotonic contention-poll budget checked BETWEEN operations; the existing
CHAT CLIENT request timeout is15s. Blocking DB operations have separate timeouts:
this is NOT a hard20s overall controller deadline or proven capacity/SLO. Other worker/process outcomes must be
observed, not stolen or reset. No new switch; relevant gates stay defaultOFF,
call ownerblank; existing payout ownernode unchanged. Do not use production.

Remaining distinction: this response barrier is NOT a proof that a response was
received by mobile, nor an exact servlet-flush-before-call guarantee. The current
intake-before-call guard and separate response-release boundary must not be
conflated. Rollback POLICY is documented in OWNERSHIP_AND_FLAGS section16; no
rollback/drain exercise or deployment has been executed. File changes and focused
results and final CLEAN/native attempt are recorded below. Neither
local result nor documentation review implies runtime sign-off.

## Implemented files and source distinctions

- BookingHttpResponseService: outside-transaction response barrier, exact native
  row/intake/origin/actor/thread proof and targeted foreground claim. Observes a
  current worker instead of taking over its lease. Interruption preserves the
  interrupt flag. Unproven/faulted authority produces a redacted business failure.
- CallIntegrationOutboxService: payload/creation/due/status/owner-bound claim for
  ONE unsent form and token/type-fenced review retention. No broad claimNextDue,
  stale-RUNNING steal, financial compensation or outbox deletion.
- BookingChatFormDeliveryService: same durable single-sender protocol; detached
  pre-send/returned snapshots so later local mutations cannot masquerade as a
  successful persistence checkpoint. First focus caught this alias in the modeled
  BSON port; that is not a claim that native Mongo previously shared Java objects.
- UserSessionController: authenticated identity passed to the response barrier
  after domain commit and lease release; normal response shape is unchanged.
  Post-commit failure adds Node's code/error fields with explicitly redacted error
  text. Offline source envelope is HTTP200/bodycode400/error=message/no data.
- SessionBookingService: correct the offline message's accidental double space;
  booking, wallet, slot and price formulas are unchanged. Domain booking remains
  durable and can return internally before intake; the HTTP controller owns this
  new response boundary. Other internal callers are not implicitly HTTP requests.
- BookingHttpResponseTest: real response/outbox/delivery services over modeled
  atomic BSON, including wait/claim loss/authority/unknown append/transaction gates.
- BookingHttpResponseWireTest: real controller/MVC, production JSON customizer
  and Java HTTP client against held loopback responses on BOTH booking aliases.
  Its domain booking service is mocked: it does NOT prove a native full booking
  transaction or live authentication. Native financial invariants are separate.
- Existing controller tests: corrected prior offline400/null-data goldens to the
  pinned source envelope, not weakened assertions. Other controllers just receive
  the additional response dependency in their isolated fixtures.
- generate-booking-http-response-fixtures.cjs: verbatim Node await/success/generic
  error/unavailable branches in isolated VM with controlled Axios promises. Ten
  response observations and offline contract; no Node boot, secrets or provider.
- ConsultationDatastoreTest: ten additional native claims/authority/transaction/
  scheduled debit retention and rejected-checkpoint methods; execution status is
  reported separately from compilation.

## Verification record

First focus:491cases,one new modeled-receipt alias failure. Fixed production
snapshot detachment; retained the failing assertion and added a native validator
case. The source trace also corrected the previously incorrect offline golden.
Second focus:493passed,0failures/errors/skips,1m40s,22:54:00 IST16Nov2026.
FINAL CLEAN:11,141passed/393suites,0failures/errors/skips;569main/405default-test
files compiled;BUILD SUCCESS,3m46s,22:58:29 IST16Nov2026. Source/config/resource/
fixture/tool freeze held after22:54:39 IST.56added local cases:33policy/service
cases and23source-expression/Java MVC/loopback observations (20response cases on
two aliases,2offline-envelope cases,1provenance check). These are NOT56complete
Node-versus-Java endpoint proofs. The wire tests mock domain booking/auth storage.

Native314-method class compiled;Docker setup failed before methods ran:
0executed,1setup error,0skips,30.653s,22:59:25 IST. All ten new native methods are
unexecuted, not passed or skipped. Read-only host checks found installed Docker
client/Desktop files but no running engine named pipe; no host configuration was
changed, and no shared datastore was used as a fallback.

Evidence under audit-20261112: maven-booking-http-focus-20261116.log (initial
failure),maven-booking-http-focus2-20261116.log (493passed),
maven-booking-http-final-20261116.log,maven-booking-http-datastore-20261116.log,
verification-summary.json. Isolated build:
C:/Users/tiwaris5/vedicmeet-build/runs/qa-booking-http-final-20261116.

Fresh static scan:415immutable Node files,747Java mappings/785Node declarations,
69of69consultation presence,47heuristic unmatched routes. Presence is not behavior.
All five legacy app/chat/payment-service/user/consultant tracked and staged diff
checks returned0. No Git state or legacy files changed; no production connection,
provider delivery or load test attempted. Relevant call/write/review defaults
remainOFF, call ownerblank; payout ownernode unchanged. Deployed state was not
inspected. Documentation-reader feedback clarified 2xx versus ACK, pre-change
versus implemented state, budget versus hard timeout, and rollback policy versus
an unexecuted rollback exercise; this is not independent code/financial sign-off.

Local rerun (never production):
`./tools/run-consultation-qa.ps1 -Offline -Clean -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-booking-http-review -LogFile audit-20261112/maven-booking-http-review.log`
Then with LOCAL Docker running, use the same runner/build directory and
`-Datastores` instead of `-Clean`, with a distinct datastore log. The runner
forces synthetic credentials, loopback and disabled execution; never import .env
or replace its endpoints with shared/production databases/providers.

## Recovery and remaining gates

Failed transport/checkpoint does not erase a committed waitlist, scheduled debit,
slot or ledger. No blanket retry/refund. The default-OFF configuration has not
been enabled. Source code remains the authority, not old Java golden expectations.
See OWNERSHIP_AND_FLAGS section16 for inactive-versus-drain/rollback constraints.

All real Mongo/Redis, running Node-versus-Java contracts, mobile/provider tests,
capacity/soak/recovery/restore, response-flush ordering and human financial review
are still release gates. Any whole-service parity claim remains NOT_CERTIFIED.
