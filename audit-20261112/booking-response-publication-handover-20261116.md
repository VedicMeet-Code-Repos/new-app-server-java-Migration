# Booking response-end-before-own-call publication —16–17 November2026

Status: LOCAL CLEAN VERIFIED; native gate blocked. Full NOT_CERTIFIED / NO-GO.
Spec62; pinned cached app production735a12d3. No deployed-version claim.

Observed: Node invokes res.json (including res.end) before its own detached initiation. Spec61's
chat2xx barrier alone does not enforce that Java response-write boundary.

Plan: register original response authority and HELD initial call in the booking
TX; prepare a private ticket after intake; configured JSON converter writes and
flushes AND closes unchanged public success, then transactionally publishes THAT call.
Consumer verifies the current published receipt before lifecycle effects.

This is not a device ACK or a global block on independent call origins. No new
money, intake append, billing clock or public response field. Failed/unknown
serialization or publication retains original work; do not force PENDING,
rebook, refund or infer mobile delivery. No generic repair tool is approved.

Relevant gates remain defaultOFF/call-ownerblank; payout ownernode unchanged.
Stop new admission before version rollback and retain compatible consumers/
exact owner for original work. Old APIs cannot publish new held work. Actual
drain, datastore/provider/mobile/load/recovery and human review remain gates.
Changed responsibilities and executed evidence are recorded below; no deployment is implied.

## Recovery limits

| Observed authoritative state | Meaning and allowed action |
|---|---|
| PUBLISHED, exact receipt, original job runnable/claimed/finished | Resume/verify SAME work; never replace receipt time or job |
| Unknown commit result | Transaction may have committed both receipt/job or neither; inspect state, never infer from exception |
| HELD/AWAITING without receipt after restart | Server write is not proven; retained for review even if client may have received it |
| Mixed/corrupt state or changed binding | Review, not automatic healing |

An in-process retry can use its same opaque ticket only after known successful
serialization, flush AND stream close/server-end. Failed or unknown close does
not meet that prerequisite. No automatic publication retry/reconstruction tool is implemented. HELD
for review is descriptive: no separate REVIEW state or approved generic repair
is added. Unresolved held/unknown work prevents claiming a completed drain or
ownership handoff; compatible consumers only drain proven runnable work.

Only when BOTH current origin and job payload lack publication markers is an
old protocol inferred. Any remaining marker requires validation; partial
deletion/corruption is not a legacy opt-out. Erasing all markers/authority is not
an authorized migration/cleanup and cannot be certified from their absence.

## Bugs caught by stronger tests

- App-context ordering: Spring Data prepended a projecting JSON converter after
  normal MVC configuration, bypassing the publication writer. Production now
  installs it first in the existing shared converter list before lifecycle startup;
  the full-context selection assertion was not weakened. Focus3:550passed,
  0fail/error/skip,07:58:39 IST17Nov2026 (2m23s).
- Actual servlet framing: JSON flush alone did not end a chunked HTTP response.
  Real local Tomcat/MVC/JDK HTTP test blocked the publication mock and timed out
  reading the full body. Red run08:03:27 IST17Nov,1error/1case (1m08s). The booking
  writer now closes its stream before publication; close failures retain HELD.
  The same regression must pass, not be replaced with a byte-flush assertion.

The servlet test uses real loopback HTTP1.1 framing but modeled publication;
it is NOT Mongo/Redis/auth/provider/full-Node/mobile/proxy/compression/HTTP2 proof.
Server end is not proof a remote device received or consumed the response.
Private receipt serializedAt is sampled after successful stream close during
publication, not a mobile-receipt timestamp or a new ringing/billing clock.
Final clean/native results are recorded below after actual execution.

First CLEAN full run:11,199cases,0assertion failures,10context-setup errors in
TransportContractIntegrationTest;BUILD FAILURE08:10:12 IST17Nov (3m36s).
The web-only slice loads global WebMvcConfigurer but excludes @Service. Its
fixture now explicitly mocks the required publication dependency, as it already
does for auth/media services, without altering production dependency requirements
or any response assertion. An added after-each check requires NO publication
interaction on these ordinary transport/auth requests. Full-context tests had
passed. Focused revalidation (transport, converter, real servlet, full context):
30passed,0fail/error/skip,08:12:21 IST17Nov (1m17s). Fresh CLEAN validation is below;
the previous failed run is retained, not relabeled as a pass.

## Changed responsibilities

- MongoSessionBookingStore/CallIntegrationOutboxService: register private original
  response authority and hold only its initial call within the booking transaction.
- BookingResponsePublication: strict origin/job/intake bindings and transactional
  receipt+release, replay validation and current consumer check.
- UserSessionController/BookingResponseEnvelope: prepare a private non-JSON ticket
  after intake; public success/data payload stays unchanged.
- BookingResponseWebConfig/ConverterInstaller/MessageConverter: select configured
  Jackson safely, finish the stream, then publish; no ordinary response changes.
- BookingIntegrationService: validate CURRENT published call authority before
  lifecycle delegation. No new timers, debits, refunds or provider transports.
- Four added local test classes plus context/transport/existing fixture updates;
  ten added native datastore methods, awaiting actual Docker execution.

No new collection or index is created. Publication uses existing private origin/
outbox IDs and same-transaction writes. The approved single scheduled cancellation
refund remains unchanged and does not authorize any new payment/financial rollout.

## Final executed evidence —17 November2026

| Gate | Actual result |
|---|---|
| Fresh CLEAN/default | 11,199passed;0failures/errors/skips;397suites;BUILD SUCCESS |
| Build | 574main/409default-test files;3m14s;08:16:06 IST |
| Freeze | No implementation/config/resource/fixture/tool/pom edit after08:12:50.627 IST |
| Added local cases | 35publication+15converter+4isolated source+1real servlet+3context=58net |
| Native Mongo/Redis | 324-method class compiled;0methods executed;1setup error;0skips |
| Native setup | Missing local Docker engine;BUILD FAILURE22.546s,08:16:46 IST |
| Fresh static scan | 747Java mappings/785Node declarations;415immutable files;69of69consultation presence;47heuristic unmatched |
| Legacy protection | Five repositories' tracked/staged diff exits0; no Git/legacy/production changes |

Logs: maven-booking-publication-verified-20261117.log and
maven-booking-publication-datastore-20261117.log in this directory.
Machine-readable totals: verification-summary.json. Default output:
C:/Users/tiwaris5/vedicmeet-build/runs/qa-booking-publication-verified-20261117.
Native failures are stored separately and do not overwrite the default reports.
All ten added native rollback/concurrency/controller cases remain UNEXECUTED.

To reproduce from the Java root in PowerShell, use the safety runner (fake keys,
closed loopback dependencies and OFF gates; it does NOT import your .env):

```powershell
./tools/run-consultation-qa.ps1 -Offline -Clean `
  -BuildDirectory "$env:USERPROFILE/vedicmeet-build/runs/qa-booking-publication-review" `
  -LogFile audit-20261112/maven-booking-publication-review.log

# Only after a working isolated LOCAL Docker engine is available:
./tools/run-consultation-qa.ps1 -Offline -Datastores `
  -BuildDirectory "$env:USERPROFILE/vedicmeet-build/runs/qa-booking-publication-review" `
  -LogFile audit-20261112/maven-booking-publication-review-datastore.log
```

Offline requires the already-cached Maven dependencies. Never replace the test
datastores with shared Atlas/Redis or real providers to get a green run.
Unverified gates: actual Mongo rollback/transaction/concurrency; whole-Node and
mobile/proxy/provider contract comparisons; load/soak/restore; approved uncertain-
outcome recovery and version-compatible fleet drain/ownership handoff; human
financial/release review. Static routes and local green tests do not certify
these. Relevant source gates stay OFF/call ownerblank,payout ownernode unchanged.
