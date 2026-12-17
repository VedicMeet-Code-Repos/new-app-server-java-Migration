# LiveKit recording SDK/HTTP projection — implementation audit

18 November 2026. Implementation and the complete local regression passed in
livekit-egress-wire-20261118-0012. All eleven input changes were delivered to the
shared Java project byte-identically. Package checks passed; no provider execution
is claimed. Full migration remains NOT_CERTIFIED / NO-GO.

## Status after delivery at 01:30 IST

- Implemented and focused-verified: source descriptor bridge, public JSON privacy
  boundary, private SDK URL getter shape, URI/storage writes, modern-only output
  request, stop classifications and managed client lifecycle. No items in the
  specification below are merely a proposed code patch.
- Final focused: **1,202 passed**, zero failures/errors/skips, 01:22:29 IST,1m10s.
- Full default: **13,695 passed / 440 suites**, zero failures/errors/skips,
  01:25:56 IST,2m51s. All440 XML reports are newer than the run start; no selection.
- All **1,191** src/tools/pom input paths/hashes match before/after the run:
  `287066A60DA032BF097034BCB0FE4A4523A6911E0DA5F5595A615D9DA823B41D`.
  Main593sources and all452default-test sources were freshly compiled in focused
  invocations; final default reused those unchanged outputs, not another CLEAN.
- Native profile compiled successfully 01:26:54 IST,23.858s: **353 written test
  methods, ZERO executed**. Two new recording metadata/persistence tests cover
  source percent encoding/precision/privacy and repeated-stop storage behavior.
  Their assertions are not execution evidence. Docker remains stopped by user choice.
- Actual provider calls, S3 arrival/playback, native Mongo/Redis behavior, load,
  restore, full Node/Java HTTP/socket E2E and owner/privacy approval remain OPEN.
- JAR built 01:27:32 IST,15.019s;1,237 archive entries. Required projection/provider/
  service/descriptor/protobuf JSON library are present. Packaged application.yml
  matches tested source. Targeted filename checks found no actual local/prod
  profiles, .env, APNs keys or test artifacts; this is not a full bytewise secret scan.
  JAR SHA256: `10E047D2E3F06FC0E0749EA38868E9B371AC349AB2934DF4417A35E82062B219`.
- Delivered 01:30:00.596 IST:11 files,3 replacements backed up and8 additions.
  Shared1191inputs matched the entire frozen set at01:30:00.435. No unrelated
  changes, legacy files or Git state were overwritten. No activation/deployment.
- Current machine receipt: `livekit-egress-verification-20261118.json`. The full
  regression proves this local input set, not full functional/release parity.

## Source and request path

Cached Node origin/production 735a12d3fe1001453d4e97cc58448fa77a7cd2f1 and
consultant app 3f52b3b39bab6ed44c84fb33d78667feafa1057d were rechecked locally,
not fetched or asserted as deployed. Consultant video.js startCallRecording ->
controller/sessions.js -> POST /api/cons/session/start-recording -> consultant
session router -> utils/classes/livekit.js -> LiveKit egress -> waitlists recording
metadata. Stop is a separate source route; the inspected mobile cleanup currently
only resets local refs. Socket.IO/Redis billing and settlement are not changed.

Java maps this through ConsultantSessionController/ConsultantRecordingService ->
LiveKitServerProvider and the same recording fields on waitlists. Execution stays
behind existing migration/session/provider switches; no new owner/flag activation.

## Confirmed source contract and red proof

Production Dockerfile uses `npm ci --omit=dev`. Its package-lock pins
livekit-server-sdk **2.15.4**, @livekit/protocol **1.46.6** and
@bufbuild/protobuf **1.10.1**. These are the primary reference, not the stale pnpm
lock (2.15.2 / 1.45.8) initially inspected. Exact installed reference versions are
guarded by the generator. Lifecycle scripts are disabled; Windows system trust
resolved the initial public-download certificate failure without bypassing TLS
or changing global settings. No application constants/bootstrap were loaded.

The Docker-locked Node protocol exposes **305** reachable field/enum signatures.
Raw Java SDK 0.13.0 exposes **299**, with **17** different metadata keys: generic
egress fields, changed AudioConfig field numbers and removed data fields.
JSON.stringify(message) calls toJSON with defaults; message.toJson() omits them.
Public JSON flattens oneofs and represents int64 values as Strings. Source URL
extraction reads internal request/result oneofs instead of public JSON.

The prior Java adapter only projected six fields, dropped supported request/legacy
result paths and precision-sensitive metadata, and emitted file int64s as Numbers.
Its service URI encoder also differed for percent signs, whitespace-only keys and
S3 paths outside the source regular expression.

Historical pnpm-only reference: 274 protocol/source callback observations.
Two grouped red tests failed (zero errors/skips), 00:32:32 IST, 1m49s. Failures
are assertion mismatches on SDK JSON and URI/storage results, not dependency or
container setup. The small red selection avoids dumping every synthetic case.
See maven-livekit-egress-red-20261118.log. Existing production code was unchanged
for that red invocation. Node callbacks use synthetic model/provider results;
parent Express auth, Mongo, Redis, S3 and actual LiveKit delivery did not execute.

## Implemented scoped specification

Use source descriptor-driven protobuf JSON with compatible default-field emission.
Preserve supported non-secret fields, nested requests/results, enums and int64
Strings. Known old SDK fields bridge by semantic name, not changed wire number;
new fields retained as unknown SDK bytes decode with the Node-locked descriptor.
Reject ambiguous mixed schemas rather than silently losing conflicting values.
Drop response fields unknown to the locked Node schema, as its JSON parser does.
Keep exhaustive schema comparison and binary decoding tests, not handcrafted
documents that bypass the adapter. Current reference: **284** codec/callback
observations, including older-server audio fields and newer generic requests.

For URL derivation only, adapt canonical protobuf oneof keys to the source
request.value/result.value view without mutating or exposing synthetic aliases.
Retain source candidate priority, first-result-only behavior, URI encoding,
waitlist update fields and response/status contracts. Keep strict isVideo===true:
the pinned route already does this, so Java's existing selection is correct.
Do not silently improve legacy request.file URL extraction: the actual Node SDK
places this under request.value.output.value, which the route does not read.
Modern fileOutputs and deprecated result.file do work and remain covered.

Security exception: new full SDK projection must not expose server transport
credentials. Clear structured credential fields before generating JSON, then
remove their re-emitted defaults. Omit S3 access/secret/session/external-ID/private
metadata/proxy fields; GCP credentials/proxy; Azure account key; AliOSS keys;
proxy configuration; webhook URL/signing key; outbound publishing URLs. Preserve
non-secret recording paths/results/other metadata. This is an explicit departure
from raw source SDK JSON, not an unnoticed response-contract change. It needs
owner/privacy review before enablement; it is not proof that arbitrary provider
free-text contains no sensitive data. Never log original SDK JSON or key values.

The real SDK transport red run found **17 failures / 26 tests**, zero errors/skips,
at 01:11:14 IST (maven-livekit-sdk-transport-red-20261118.log). The old Java file
overload sends both file and fileOutputs, unlike Node. The EncodedOutputs overload
sends only the modern array. Additional failures cover string whitespace handling,
empty stop IDs, already-complete classification and one-client-per-wrapper reuse.
No Kotlin/OkHttp linkage failure occurred on these tested paths; no dependency
upgrade was made to hide an unproven compatibility problem.

Implemented and locally verified: HTTP412 OR exact failed_precondition OR any of
the case-sensitive message markers `EGRESS_COMPLETE`, `cannot be stopped`,
`no response from servers` returns the source
two-field completion object, not a fabricated normal EgressInfo. Exact JSON
Content-Type matching, malformed JSON, object/array message coercion, BOM handling
and trailing JSON are compared with actual Node SDK-generated observations.
Other stop errors still flow to the existing route's success/null contract.
Client initialization is lazy, synchronized and default-OFF; shutdown closes its
owned pool. A 60-second total deadline follows Node's default; disabling opaque
connection retries is an explicit side-effecting-POST safety choice, not a provider
performance result. Error classification has a 16KiB parser cap; Retrofit buffers
the body before this, so this is NOT a complete transport memory bound. Oversized
errors fail closed rather than being classified as successful completion.
All provider responses are synthetic. No new recording admission, retry,
idempotency, ownership or automatic-stop policy is invented.

## Verification and delivery gates

Exact schema/codec, source callback/URI/storage comparisons, 64 parallel pure
projection calls, 32 concurrent client acquisitions, default-off/no-client-call
checks, concrete SDK transport interception and existing recording/controller
tests all passed locally. These tiny synthetic concurrency checks are NOT a
100-user load/soak test. The actual Node oracle has284 codec/callback observations
and34 SDK-HTTP/error cases; observations and schema-signature counts are NOT test
counts. The17 known schema metadata differences are unrelated to the17 failures
in the initial26-test transport red run.

Recording/token controllers require consultant authentication, @MigrationWrite
(`MIGRATION_WRITES_ENABLED=false`) and consultant-session execution
(`CONSULTANT_SESSION_EXECUTION_ENABLED=false`). Provider readiness additionally
requires `LIVEKIT_ENABLED=false` to be explicitly enabled and valid LiveKit
configuration. Start also requires configured S3 destination credentials. Existing
defaults/owners were not changed. Requirements listed here are not activation advice.
No new recording-specific approval/ownership gate is claimed to exist.

Public response parity is qualified by the enumerated credential omissions.
Preserving a legacy request in JSON does not mean Node can extract a URL from it;
that separate getter behavior is independently tested. Native execution/provider
S3 playback/load/restore/HTTP+socket E2E, room ownership/privacy and human approval
remain open despite the local pass.

PRE-CHANGE copy provenance only (not the final tested snapshot): the original
shared tree and initial isolated copy each had1183 src/tools/pom input paths,
57355C2A5DBF7BBD6CA07D52268F53AAC68260E4757CFFB517286500BD1CA655.
Then three files changed and eight were added: final tested/delivered set1191,
287066A60DA032BF097034BCB0FE4A4523A6911E0DA5F5595A615D9DA823B41D.
The1191-input hash is the one checked before/after the complete default run and
after delivery; the1183-input hash only guards the untouched pre-delivery target.
Do not overwrite unrelated shared edits. Preserve the legacy files and Git state.

## File-by-file handover and rollback

| Delivered path (relative to Java project) | Change |
|---|---|
| src/main/java/com/vedicmeet/appserver/media/LiveKitServerProvider.java | Modern-only recording output, source stop classifications, whitespace handling, lazy managed client/deadline/shutdown |
| src/main/java/com/vedicmeet/appserver/media/LiveKitEgressProjection.java | New source-descriptor bridge, non-secret public JSON and private getter view |
| src/main/resources/livekit-egress-descriptor-node-735a12d.json | New generated Docker/npm-locked protocol metadata, no actual credentials |
| src/main/java/com/vedicmeet/appserver/consultant/ConsultantRecordingService.java | Source getter/URL normalization and percent/S3 behavior; no money/call-state change |
| src/test/java/com/vedicmeet/appserver/media/LiveKitEgressProtocolParityTest.java | 1,142 codec/source callback/getter/schema/isolation assertions |
| src/test/java/com/vedicmeet/appserver/media/LiveKitEgressTransportParityTest.java | 39 actual-SDK intercepted HTTP/client lifecycle/parser-bound checks |
| src/test/resources/livekit-egress-node-735a12d.json | 284 synthetic binary/source callback observations and schema signatures |
| src/test/resources/livekit-transport-node-735a12d.json | 34 actual Node SDK transport/error observations; no saved authorization headers/JWTs |
| tools/generate-livekit-egress-fixtures.cjs | Reproduce descriptor/codec callbacks from pinned cached source without provider/datastore |
| tools/generate-livekit-transport-fixtures.cjs | Reproduce pinned SDK requests/error classifications with in-memory fetch |
| src/datastore-test/java/com/vedicmeet/appserver/consultation/ConsultationDatastoreTest.java | Two new native recording metadata tests; compiled, NOT executed |

Original three files are backed up under
`C:/Users/tiwaris5/vedicmeet-build/delivery-backups/livekit-egress-20261118-0130`,
with their relative paths preserved. Nothing was deleted or committed. For a
reviewed rollback, restore those three exact originals and remove only the eight
listed additions after checking for later edits, then rerun default QA. No rollback
was executed. Disabled configuration and absence of routing/deployment changes
mean no production traffic was switched by this delivery.

## Evidence and local reproduction

- Current full log: maven-livekit-egress-full-default-20261118.log.
- Final focused: maven-livekit-sdk-transport-focused2-20261118.log.
- Native compile only: maven-livekit-egress-native-compile-20261118.log.
- All earlier red/failed attempts remain, including the historical pnpm-only
  codec evidence and subsequent Docker-lock bridge/map-entry corrections. Those
  older green selections do not certify the Docker build on their own.
- The source-oracle generators use only pinned cached Git source and synthetic
  fixtures. Versions and npm package integrity match source package-lock; public
  downloads used lifecycle-scripts-disabled installs and system trust, no TLS bypass.
  Reference Node26.13.1 differs from source Docker Node20 and is not deployed proof.
- Generated fixtures/descriptors are checked in; running Maven does not install
  Node packages or invoke the generators. Regeneration requires the isolated
  reference packages and cached source SHA documented in their headers.
- From the Java project: `./tools/run-consultation-qa.ps1 -Offline` runs default
  isolated QA. Remove Offline only if build dependencies need public download.
  Supply Test=LiveKitEgressProtocolParityTest,LiveKitEgressTransportParityTest for
  the two new scoped classes. Never pass Datastores or SmokeStart as part of this
  receipt: Docker/provider/shared-data startup was not authorized.
- A packaged executable is not a usable production service with default gates and
  closed test datastores. Local API startup needs isolated test Mongo/Redis first;
  no real/shared datastore URI or provider credential is required or printed here.
