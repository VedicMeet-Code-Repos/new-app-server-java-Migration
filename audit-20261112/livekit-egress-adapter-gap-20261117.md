# Recording adapter: next verification surface

> Historical read-only finding, superseded by the18November spec71 implementation/
> local verification/delivery receipt: livekit-egress-verification-20261118.json.
> Clarification from actual Node SDK: modern request.fileOutputs and deprecated
> result.file URLs work; legacy request.file is nested under output.value and is
> NOT extracted by the source route. That source outcome was retained, not fixed
> silently. Projection/transport corrections are locally verified, but actual
> provider/S3 playback and room/waitlist ownership/privacy approval are still open.

Read-only follow-up, 17 November 2026. Not an implementation or provider
verification receipt; the payment/history increment includes no media files.

## Observed boundary

Pinned cached Node origin/production 735a12d3fe1001453d4e97cc58448fa77a7cd2f1:
consultant session start/stop-recording routes call utils/classes/livekit.js and
derive a URL from fileResults, the deprecated single result, or request.value.file /
request.value.fileOutputs filepath. Request-only EgressInfo is explicitly supported.

Java LiveKitServerProvider.document projects only egressId, roomId, roomName,
status, fileResults and error. ConsultantRecordingService.recordingUrl still
looks for those source result/request variants, but the concrete provider adapter
cannot deliver them. A synthetic response containing only a request filepath can
pass a service mock yet lose its URL at the actual SDK boundary. This is a structural
gap; the frequency in real provider responses has NOT been measured. Do not infer
a live S3 or codec incident from this inspection.

## Required proof and fix sequence

- Build actual cached Java LiveKit protocol EgressInfo messages offline for
  fileResults, deprecated result and each supported request filepath variant.
  Exercise the concrete adapter and then the recording URL/write flow, not only
  a mocked LiveKitProvider document.
- Confirm field names, enum/numeric status and int64 serialization against the
  pinned Node SDK/protocol reference. Two existing provider tests do not prove
  all response projections.
- Preserve the non-secret URL/path fields used by the source. Do NOT blindly dump
  a protobuf request: its destination can contain S3 credentials. Establish and
  test a public-response redaction boundary. Actual provider redaction behavior
  is to verify; no live credential leak is claimed.
- Keep execution OFF. TEST recording, S3 object arrival/playback, stop/idempotency
  and owner/privacy review remain necessary before production ownership.

Pre-existing authority risks remain separate: some source room operations lack
persisted room ownership and recording writes use only a waitlist _id. Java retains
source behavior behind disabled gates. A local adapter pass cannot authorize this
surface without the coordinated mobile/room authority and privacy decision.

No provider, storage, datastore, notification or media process was invoked for
this follow-up. No media implementation file was changed.
