# Notification reader and admin sender — review handover

Status: CLEAN isolated compile/test succeeded: **7,998 tests passed**, no
failures/errors/skips, **259 suites**. This is **NOT release approval**. All
execution defaults remain OFF; no live data/provider/Node changes.

The separate datastore profile compiled 70 methods, then failed Docker discovery
before executing any: **0 executed methods, 1 setup error, 0 skips**. Do not count
these as passed integration tests. Running Node-vs-Java comparisons, TEST provider
delivery, load/soak and production cutover are NOT_RUN. Full migration: NO-GO.

## Confirmed findings

1. Java unread count used an empty receiver predicate, counting unrelated users'
   notices. The inspected Node auth/cache returns hydrated Mongoose documents;
   its id virtual is present and the correct notifications model casts it.
2. Java treated cached ISO-string creation dates as missing, reducing the list
   window to yesterday or widening count to epoch. Node preserves the creation
   date; an absent count date actually fails casting.
3. Admin send/schedule/cancel returned invented noop success. There was no
   sidecar delivery at all. Instant payload also incorrectly used schema-trimmed
   strings instead of the original HTTP strings.
4. Newly enabled transport needs the existing Node validation boundary before
   execution; preserve Joi field ordering, failure status/body and input merging.

## Change map

- `notification/NotificationService`: scoped ObjectId count; Date/ISO date
  handling; explicit missing-date failure; calendar-day boundaries and a test
  clock seam. No database/index updates. Existing read-marker operations retained.
- `notification/AdminNotificationClient`: dual-gated existing sidecar API over
  the existing HTTP transport. TLS validation; DELETE JSON body; HTTP failures;
  schedule-specific logical rejection; no implicit request retry or fake success.
- `admin/AdminNotificationService`: actual delegation; readiness before insert;
  stored trimmed/defaulted campaign vs original outbound payload and saved ID.
  Adds Mongoose's initial document version. Retains explicit nulls and validates
  the raw campaign's required userType/enums before insertion, including when
  middleware validated a different decrypted/merged copy. No background worker.
- `notification/NotificationRequestValidation`, generated schema resource, and
  `AdminNotificationController`: exact targeted admin validators and source
  400/500 validation responses before the three transports; original body/query
  are not rewritten by validation.
- `application.yml`, `.env.example`: new independent admin transport flag false
  and an empty target URL. QA runner forcibly clears the new enable flag too.
- Two offline generators plus source, client, service and MockMvc regressions.
  The existing real-datastore profile has two additional audience/read-state cases.

## Source and confidence boundary

Cached production `735a12d3fe1001453d4e97cc58448fa77a7cd2f1` was read, not edited.
It is not asserted to be the deployed revision. Reader regression oracle uses
real disconnected Mongoose 8.9.3, its actual notification schema and synthetic
hydration shaped like the inspected auth cache. Validation oracle uses actual
Joi 17.13.3 and pinned middleware with a fake decryptor. The generators never
require the full Node service, load credential files or open database connections.

Initial red run: 18 reader cases, six failures, no errors/skips. First corrected
targeted run: 52 tests passed; expanded focused run: 199 tests passed. A subsequent
full run caught a test-oracle artifact: a Date subclass altered the expected
Mongoose error text. The generator now freezes time while returning native Date
objects; the application message was NOT changed to match the faulty fixture.
Final full evidence:

- `maven-notifications-verified-v2-20261113.log`: 7,998 passed, 259 suites.
- `maven-notifications-datastore-20261113.log`: bootstrap failed (Docker), zero
  of the 70 compiled methods executed.
- `verification-summary.json`: report totals and explicit outstanding gates.

The earlier approved scheduled-session cancellation still uses ONE atomic refund
(`booked minutes × booked price`) behind the original terminal claim, wallet/
ledger transaction and required outbox. This notification pass changes no money
path. Real transaction rollback/concurrency proof remains in the unexecuted
datastore gate; local mocks alone must never be described as that proof.

## Run locally (isolated/fake configuration only)

```powershell
./tools/run-consultation-qa.ps1 -Offline -Clean `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-notifications-20261113 `
  -LogFile audit-20261112/maven-notifications-repeat.log

# Requires a working LOCAL Docker engine; a setup error is not a pass or skipped coverage.
./tools/run-consultation-qa.ps1 -Offline -Datastores `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-notifications-20261113 `
  -LogFile audit-20261112/maven-notifications-datastore-repeat.log
```

Generators are optional developer tools, not Maven prerequisites. Install EXACT
Mongoose 8.9.3 and Joi 17.13.3 in a separate `vedicmeet-build/node-oracles` directory
with install scripts disabled; do not change the Node repo or its package files.
Then run the two notification generators from the Java root. Fixture dependencies
are not provider or production credentials.

## TEST rollout and rollback checklist — NOT authorized/enabled here

1. Verify current deployed Node/sidecar SHAs, TLS and a reachable TEST sidecar URL.
2. With both flags still OFF, verify auth and disabled-route responses. Do not use
   any production token, user, notification topic or Mongo/Redis endpoint.
3. Validate caller-only count/list and cached login dates in isolated Mongo.
4. Enable one targeted TEST route/request owner only. Test instant (stored row +
   submitted ID + delivery), future schedule, cancellation before execution and
   cancellation after execution. Compare mobile/admin responses against Node.
5. Exercise DB failure before insert, sidecar timeout after insert, duplicate
   operator request, invalid TLS and worker restart. Reconcile uncertain campaign
   states; never blindly retry an ambiguous send.
6. Roll back by disabling admin transport and routing requests back to Node.
   Already accepted/scheduled sidecar jobs persist and may need explicit cancel;
   flag rollback does not retract a push or delete financial/session data.

## Still not established by this pass

No full mobile/admin notification contract certification, actual sidecar/provider
delivery, Node-vs-Java running-server comparison, Mongo rollback/Lua concurrency
proof, model/index/TTL sign-off, load/soak or production cutover. The source admin
count and read-notification bugs are not silently changed here. Existing raw
mark-read authorization and legacy history/data inconsistencies need separate
review. The full migration goal therefore remains open and NOT_CERTIFIED.
