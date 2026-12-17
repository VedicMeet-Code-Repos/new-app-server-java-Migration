# OTA route-family migration —17 November2026

Status: OTA compiled snapshot LOCAL PASS; CURRENT WORKTREE CHANGED AFTERWARDS.
Follow-up compilation failed before native setup. Full migration NOT_CERTIFIED /
NO-GO. This document is not release or financial approval.

## Source and flow

Cached Node production735a12d3: app-updates.js, bundle-storage.js, cache.js.
14declared routes under /api/updates; Java previously had one manifest route.
Release operator/app client -> /v2/updates -> OTA service -> local update-bundles
and optional S3 -> shared Redis JSON cache. Actual current mobile OTA consumption
is not proven. No Mongo, wallet/ledger, consultation timer or notification writes.

All14route implementations now exist in UpdatesController and
UpdatesOperationsController. See MIGRATION_SPEC.md section63 for method-by-method
request/status/body/storage/cache rules. Written is not verified behavior.

## Compatibility and deliberate differences

- Preserve raw manifest/theme responses, bundle bytes, MD5/SHA256, size formatting,
  local/S3 precedence, source messages/statuses, source cache keys/TTLs and ordering.
- Five formerly anonymous release writes now require an authenticated ADMIN and
  @MigrationWrite; SUB_ADMIN is NOT a code-release role. This deliberate security
  change needs release-tooling header verification. Anonymous writes are NOT
  certified compatible. All OTA execution/review/clear flags defaultfalse;
  OTA owner defaultsblank. Explicit enablement requires flags=true and owner=java.
- Existing global migration-write gate is still required; clear has a separate
  defaultfalse flag. Direct service guards repeat authority; enabled misconfigured
  boot fails. Disabled startup does not mkdir files or call S3. No flag was enabled.
- Unexpected error details are redacted to OTA_OPERATION_FAILED. Runtime fields
  keep source names, but nodeVersion honestly says Java/<version>; paths/times/
  runtime values are environment dependent, not source byte-parity claims.
- Transport permits50MiB/file and52MiB/request (MULTIPART_MAX_*); domain media
  validation keeps its existing10MiB cap. Proxy/rate/resource limits need review.
  Explicit legacy MEDIA_UPLOAD_MAX_* caps are retained as fallback overrides;
  new MULTIPART_MAX_* settings take precedence. Lower operator caps can still
  reject large OTA uploads until deliberately reviewed/changed.
  OTA reads are bounded50MiB, not arbitrary-size read compatibility.
- Only fixed storage names are accepted; writes require a dedicated namespace
  named update-bundles and reject symlink paths. Do not share it with user files.

Source quirks retained: bundle uploads write LOCAL ONLY, do not invalidate caches
or upload S3; an older cloud object may shadow them. Status/health inspect local
files, not cloud inventory. Theme paths use local themes/manifest.json. Generated
manifest writes locally then uploads S3 then invalidates cache; provider failure
can leave a local release without cache invalidation. No automatic retry/rollback.
Clear removes top-level files sequentially, then fails on a directory (including
themes/) after possible partial deletion; no recursive delete, S3 delete or cache
invalidation. It is a protected test utility, NOT a safe production rollback.

## Verification scope and failures retained

tools/generate-ota-fixtures.cjs executes actual pinned Node router AND storage
helper with synthetic filesystem/cache/runtime ports.88input scenarios span all
14routes. Not a running Node Express stack, real Redis, AWS or device test.
Java compares complete bodies/status/explicit headers/bytes/cache calls and final
file contents after documented diagnostic/runtime/path/clock normalization.
Other JSON data is not normalized away. Golden expected outputs are not edited
to make Java pass. All file mutations are under JUnit-owned temporary namespaces.

First focus failed16of85source/provenance cases. Synthetic cache recorder's generic
List inference and empty-JSON file observer needed correction; original Node
expectations retained. The application context,23safety cases and3real SDK loopback
cases passed. Second attempt caught an incorrect MockMvc builder method name in
the newly added test setup; fixed to addInterceptors without removing checks.
Subsequent focused/CLEAN/native results will be recorded after actual execution.

Focused3:135passed,0fail/error/skip,BUILD SUCCESS1m56s,11:44:03 IST17Nov2026.
That included the original84source cases,23safety cases,3SDK loopback cases,8MVC
cases,5context cases and11transport cases. Final scope adds4source duplicate/save-
failure scenarios,8actual-source size formatting cases and1honest-runtime check.
These additions require fresh CLEAN verification,not an assumed green result.

Pre-wire-check CLEAN:11,333passed/401suites,0fail/error/skip,6m47s,11:52:23 IST.
This was an intermediate checkpoint,NOT the final state. A stronger actual-app-
converter test then FAILED all3literal cases11:56:24 IST (3m14s):null->empty,
quoted hello->unquoted hello,empty JSON string->empty. Direct handler comparison
had hidden the framework shortcut. OtaJsonBody now supplies NullNode/TextNode
only for OTA JSON results. Original failing assertions remain,and a standard
String-writer-before-Jackson chain gets the same regressions. No global/plain-
text response change. Focused revalidation:154passed,0fail/error/skip,2m36s,
11:59:56 IST17Nov2026,including the3original failing app-chain cases and3standard-
chain cases. Final configuration additionally preserves explicit legacy upload
caps,with a static-YAML placeholder-resolution regression. Fresh CLEAN is below.

New fixture version has88handler cases+8actual Node formatting cases; source
expectations remain generated. Full running Node Express/JWT/provider/conditional-
header behavior is not established by synthetic handler ports. This distinction
is a verification gate,not permission to declare full HTTP parity.

New MVC tests exercise anonymous/ordinary/sub-admin/admin gating, independently
closed write switches, real multipart selection, array-body missing-property
validation, duplicate multipart fields and upload/download/manifest/theme chain.
Their principals/account lookup are synthetic; the existing transport slice also
tests these routes through its actual JwtAuthFilter with mocked token/account
ports. SDK tests use only loopback HTTP and synthetic keys, not AWS delivery.

## Release and rollback gates

Before enabling: verify identical Node/Java local volume+S3 prefix+CDN and Redis
contents, proxy host/base URLs, release-tooling admin auth, size/rate limits,
signed-artifact/version/rollback policy, one active release writer and real
TEST S3/CDN/device reads. Source-compatible /api/updates URLs in returned manifests
require reviewed gateway routing; local Java /v2 prefixes are not a gateway setup.
No cross-process artifact transaction, fleet quiesce or automatic rollback is
claimed. Never enable two writers against shared artifact state.

Rollback: close OTA write admission on every replica, retain artifacts, restore
the previous reviewed version/cache/CDN/gateway route. Never use clear as rollback.
Native Mongo/Redis, full Node/mobile/provider/load/restore verification and human
financial/release review remain independent full-migration gates. See also
native-callback-gap-20261117.md for the still-missing native decline path.

Leaving that callback on Node is not approval to split its calls into Java:
the old handler ignores Java owner/attempt fences. Keep the whole consultation
write family on Node until callback/routing safety is resolved and verified.

## Final executed checkpoint and concurrent-edit stop

| Evidence | Actual result |
|---|---|
| CLEAN compiled snapshot | 11,340passed;0failures/errors/skips;401suites;BUILD SUCCESS |
| Timing / compilation | 6m08s;12:06:45 IST17Nov2026;577main/413default-test files |
| OTA source cases | 88actual handler/helper observations+8actual formatting cases+provenance=97tests |
| Other focused coverage | 25safety/config cases;11MVC;3real SDK loopback;8context including3actual-chain literals;11transport |
| Net new local cases | 141above previous11,199checkpoint |
| Static checkpoint | 760Java mappings/785Node declarations;415immutable files;69of69consultation presence;34heuristic unmatched |
| Follow-up datastore attempt | MAIN COMPILATION FAILED before test setup;0native methods executed |
| Failure evidence | unresolved OfferTimeWindow in concurrently edited MongoSessionOfferStore;12:08:52 IST,1m11s |

Logs in this directory: maven-ota-verified-20261117.log (passing snapshot) and
maven-ota-datastore-20261117.log (pre-test compilation failure). The324written
datastore methods did NOT execute. This attempt never reached Docker setup;
the independently observed missing local Docker pipe is not this run's reported
failure. Machine-readable distinction is in verification-summary.json.

After the passing run,edits arrived in OfferEngineService,OfferConsumeService,
new OfferTimeWindow,MongoSessionOfferStore,UserSessionCommandService,and then
PushNotificationService,CallIntegrationOutboxService,QuickQueryDistributionService.
This increment did not make or overwrite those edits. The native attempt
recompiled against the moving tree and failed. The green default reports apply
ONLY to the earlier compiled snapshot,NOT the current worktree. Its first
post-suite change was observed12:06:53 IST,after the12:06:45 completed default run.
Do not package/deploy the subsequently partially recompiled QA classes.

No further source changes or builds will be started in this increment until
writers are coordinated. Next: let the other writer finish or pause its edits,
review the combined tree,then run a fresh isolated CLEAN suite and datastore gate.
The missing native callback,real Node/mobile/provider/conditional-header/load/
restore and human financial/release gates remain. Relevant execution flags stay
OFF;legacy/Git/deployed settings were not changed by this increment.

Once the source tree is coordinated,reproduce with the safety runner from Java
root (no .env import,fake keys,closed loopback datastores,OFF switches):

```powershell
./tools/run-consultation-qa.ps1 -Offline -Clean `
  -BuildDirectory "$env:USERPROFILE/vedicmeet-build/runs/qa-ota-review" `
  -LogFile audit-20261112/maven-ota-review.log

# Separately;requires a working isolated local Docker engine:
./tools/run-consultation-qa.ps1 -Offline -Datastores `
  -BuildDirectory "$env:USERPROFILE/vedicmeet-build/runs/qa-ota-review" `
  -LogFile audit-20261112/maven-ota-review-datastore.log
```

Offline assumes cached dependencies. Never substitute shared Atlas/Redis or live
providers for missing local dependencies. No production configuration is enabled.
