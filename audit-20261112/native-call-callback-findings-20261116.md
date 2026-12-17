# Native notification-receipt ingress: confirmed remaining call-flow gap

16 November 2026. Discovery only; **not implemented or production-approved**.
Cached Node production 735a12d3fe1001453d4e97cc58448fa77a7cd2f1; consultant mobile
3f52b3b39bab6ed44c84fb33d78667feafa1057d; user mobile
a70b65fdb6ed8dd92293e4b95bc3da6326443c9b. These are not deployed-SHA proof.

## Actual current flow

Java/Node incoming-call payload -> Android native incoming UI/notification ->
ListeningForSilentNotificationPing.enqueuePost -> POST
/api/listening-for-silent-notification -> waitlist.logs append -> on decline,
CallManager.cancelCall. Node rest-apis/index.js declares this route without auth.
It uses body.sessionId (waitlist ID, NOT chat thread ID), requestMadeBy and
confirmationRecievedFrom. Native helpers in BOTH apps send no JWT/provider proof.

Known callers in android/app/src/main/java/com/testing:

- ReactNativeUtils: nativeCallNotification on notification display.
- IncomingCallActivity: nativeIntent on entry; nativeCallUserAction with accept or
  decline on the corresponding button.
- ListeningForSilentNotificationPing copies callData JSON, overwrites local role
  and confirmation fields, adds action, then uses the hardcoded API URL. It does
  not read a logged-in token or attach an Authorization/vm-user-auth header.

Node logs only nativeCallNotification and nativeCallUserAction (not nativeIntent).
The recorded callBy is the opposite party. A decline calls cancellation unless
the fetched status is progress/completed; accept here is a log, NOT acceptCall.
Success has no code/data: {success:true,message:"Notification received successfully"}.
Failures are HTTP500 with success:false/message/error/data:null. Raw error strings
are not a safe Java contract to preserve verbatim. No request was sent here.

## Why a server-only token addition is not a completed fix

The user app's index.js background incoming_call branch constructs a fresh
callDataString with ONLY callId/callerName/callerImage/sessionId/callMode, then
passes it to openIncomingCall. Extra FCM fields, including any new attempt or
receipt capability, are lost. ReactNativeUtils also logs callData; shipping a
bearer capability in that value without redaction would introduce a token leak.
Existing native echo code is therefore not proof an extra field survives the
whole delivery path. Consultant paths and iOS require their own end-to-end trace.

An unsigned sessionId/role body is not authority. Reading the latest attempt from
Mongo after receiving an old decline would let stale delivery target a replacement
attempt. The existing Java CallCancelService.cancelPendingAttempt instead requires
the ORIGINAL attempt; do not replace that with cancelCurrent for this ingress.

## Required coordinated implementation and acceptance

1. Specify authenticated evidence bound to original waitlist, attempt, participant,
   delivery lifetime and allowed receipt/actions. Never reuse room IDs, JWT secrets
   or raw FCM device tokens as a public callback capability.
2. Propagate that evidence through every foreground/background/killed-state Android
   and iOS payload transformation, without logging it. Update the native request
   URL through reviewed gateway/client configuration rather than guessing aliases.
3. Verify evidence before any log write or cancellation. Validate role/owner/body
   binding, reject tamper/expiry, deduplicate receipts and bound log growth. Do not
   silently treat an accept receipt as call acceptance.
4. Bind original attempt into the existing durable terminal protocol and keep its
   atomic pending-only checks, money/idempotency and outbox recovery. A late decline
   must never cancel progress, a replacement attempt, or a different account.
5. Default OFF behind reviewed Java call/ingress ownership and global writes. Old
   Node deliveries cannot be blindly routed to a Java-only proof contract; agree
   old-client routing/deprecation before activation.
6. Test malformed/forged/replayed/late/nativeIntent/accept/decline receipts; both
   actors; duplicate actions; disconnect/rejoin/acceptance races; callback failure
   after commit; actual Mongo/Redis recovery; and BOTH real apps in killed state.

No mobile, legacy Node, Java callback mapping, credentials, call execution or
gateway behavior was changed in this discovery. Full call parity remains open.
Continue other migration work; this finding is not a reason to claim the whole
goal blocked or completed.
