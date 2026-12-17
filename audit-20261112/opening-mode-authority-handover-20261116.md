# Scheduled/Exotel opening-mode authority — 16 November 2026

Status: locally implemented and verified; native/runtime parity unverified; NOT_CERTIFIED / NO-GO.
Specification: MIGRATION_SPEC section60; immutable cached Node735a12d3.

Three confirmed gaps: scheduled mode=session rejected by opening validation;
Exotel request audio rejected against stored chat; scheduled continuation
incorrectly user-started instead of system-started. Preserve source notification
modes and neither-side auto-accept for system continuation. No price, wallet,
refund, duration or scheduled rejoin changes are authorized by this increment.

## Implemented path and boundaries

App booking/queued consultation -> lifecycle or scheduled continuation ->
CallOpenService -> preparation transaction -> private outbox -> admission
transaction -> Redis/pending cache -> FCM/VoIP or Exotel -> original ring timer.

| Path | Stored mode | Initiation/wire | Courier | Auto-accept |
|---|---|---|---|---|
| Regular app call | chat/audio/video | same/same | app | Source role rule |
| Scheduled pending continuation | chat | session/session | app | Neither, system-started |
| Exotel audio | chat, or historical audio | audio/chat | exotel | Existing provider flow |

Stored chat needs explicit Exotel metadata to authorize PSTN. Historical audio
allows absent/exotel metadata, not a contradictory provider. Invalid phones
remain review, not a claimed Node-equivalent VoIP fallback. Requested-mode
metadata is preserved, not globally overwritten. No raw device tokens added.

New private preparation policy v3 binds stored/requested/courier values and the
existing quote. Preparation and both admission/execution Mongo write filters
fence those values and session kind. A changed/old/incomplete receipt cannot
authorize a pending record, provider send or fresh timer. Existing attempt and
claim fences remain in force. Native transaction behavior is a separate gate.

No changes to 4h runtime lifetime, 60s app/30s initial PSTN missed clocks, callback-
owned later deadline, 7s consultant delay, prepaid settlement/refund, pricing or
scheduled rejoin watchdog. A source/guard-started scheduled call retains the 7s
delay; it does NOT get an immediate consultant send or a later missed deadline.

## File changes

- CallOpeningModes: source-aware compatibility and exact mode snapshot/fence.
- CallOpeningPreparationStore: permit session only on a compatible scheduled row;
  accept genuine audio/PSTN stored-chat rows; prepare v3 work in the existing TX.
- CallOpeningEvidence: pin stored/requested/courier metadata and reject mutation.
- CallOpeningAdmissionStore: mode/session-kind fencing at begin and execution.
- CallContinuationService: pending scheduled continuation uses system callBy.
- CallOpeningModePathTest: real Java opener/stores/delivery and real lifecycle/
  continuation path, with synthetic Mongo and mocked Redis/provider transports.
  Includes mode mutation, malformed combinations, invalid phones, lost authority,
  replay/unchanged deadline and source-expression observations.
- CallOpeningPayloadsTest/generator: add scheduled source payload cases.
- generate-call-opening-mode-fixtures.cjs: isolated pinned Node booking, opening,
  timer and notification expressions. Synthetic phone normalization stub;
  NOT a running Node service or provider test.
- ConsultationDatastoreTest: six new native mode/reservation/rollback cases.

## Verification record

Initial focused compile exposed two ambiguous Mockito overload matchers in the
new test harness; changed to explicitly typed ClaimedJob matchers. Second focused
run:353 cases,one failure in a NEW test expecting immediate scheduled completion.
Source requires 7s consultant delay; corrected the observation to assert the
original delay AND unchanged 60s deadline, not to remove the delay from code.
Also verify a prepaid scheduled call can open with zero remaining wallet and
live-mode switches off, matching the source lifecycle exception.

Final focused run:356passed,0failures/errors/skips. FINAL CLEAN:11,085passed/
391suites,0failures/errors/skips;568main/403default-test files;BUILD SUCCESS,
3m43s,22:33:29 IST16Nov2026. Source/config/resource/fixture/tool freeze held
after22:29:42 IST.54additional local cases:39composed/adversarial tests (including
15mode-expression observations) plus15new scheduled payload cases. They are NOT
54whole-service endpoint comparisons. Native304-method class compiled;Docker
setup failed before any method ran:0executed,1setup error,0skips,30.679s,
22:34:31 IST. The six new native methods remain unexecuted, not passed or skipped.

Evidence: maven-opening-modes-focus3-20261116.log,
maven-opening-modes-final-20261116.log,maven-opening-modes-datastore-20261116.log,
verification-summary.json (all under audit-20261112). Isolated output:
C:/Users/tiwaris5/vedicmeet-build/runs/qa-opening-modes-final-20261116.

Static scanner re-read415immutable source files:747Java mappings/785Node
declarations,69of69consultation presence,47heuristic unmatched routes. Counts are
not verified endpoint parity. All five legacy app/chat/payment-service/user-app/
consultant-app tracked and staged diff exit codes were0. No Git mutation, fetch,
shared/production connection, provider call or load test was attempted here.
Relevant write/call-runtime/review defaults remainOFF and call/related owner
selectors blank. Existing payout owner defaultsnode, unchanged (not all owners
are blank). Deployed state was not inspected.

Rerun with local Docker available (never production):
`./tools/run-consultation-qa.ps1 -Offline -Clean -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-opening-modes-review -LogFile audit-20261112/maven-opening-modes-review.log`
then the same runner/build directory with `-Datastores` instead of `-Clean` and
a separate datastore log. It forces synthetic secrets, loopback and disabled
execution gates; do not import .env or substitute production database/provider URLs.

A passing mock or compiled native test is not runtime parity or human/financial
sign-off. Documentation-reader feedback led to explicit wire-mode, versioned
recovery, correct preparation/outbox/admission order and drain-versus-inactive
explanations. This was documentation review, not independent implementation approval.

## Safe rollout/rollback and remaining work

No gates enabled by this change. Relevant inactive call baseline stays defaultOFF/
call ownerblank; the pre-existing payout owner remainsnode.
Active drain (if separately authorized) keeps compatible consumers and the exact
original owner until reconciled. v3 refuses v2 receipts and v2 cannot consume v3
work: no automatic receipt conversion or generic REVIEW-resolution tool exists.
Drain/reconcile old prepared, active or unknown provider work BEFORE changing
fleet ownership. Never delete receipts, clear Redis, redial unknown provider
outcomes or start a new ring to bypass review. See OWNERSHIP_AND_FLAGS section15.

Legacy/Git/shared-provider/production non-mutation remains a constraint; tracked-
tree checks above are not proof of deployed state or permission for a cutover.
Still required: real Mongo/Redis tests, whole Node-versus-Java TEST contract diff,
mobile/provider tests, capacity/soak/recovery/restore, operational review and human
financial release. Earlier Java booking HTTP timing, other intake origins and
approved receiver/operator recovery remain separate gaps. Full migration NO-GO.
