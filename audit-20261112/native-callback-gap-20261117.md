# Native call callback — confirmed missing route and release dependency

Cached Node production735a12d3: POST /api/listening-for-silent-notification in
rest-apis/index.js. Both pinned Android apps reference that exact public URL from
android/app/src/main/java/com/testing/ListeningForSilentNotificationPing.java.
It posts confirmationRecievedFrom,requestMadeBy,optional action and callData.
No JWT/header or provider signature is sent. ReactNativeUtils echoes native
notification receipt;IncomingCallActivity echoes intent/accept/decline.

Node appends source-shaped logs (callBy is opposite requestMadeBy),then for decline
reads the waitlist and calls cancelCall if not progress/completed. The cancellation
can trigger scheduled refunds and other state changes. Java currently has no route.
Do not add an unauthenticated session-ID cancellation shortcut to the existing
atomic terminal protocol. It must retain attempt/party/owner/state fencing.

The user-app index.js reconstructs callDataString with a field whitelist before
openIncomingCall;extra FCM capability fields are discarded. The consultant entry
also reconstructs its payload. A server-only signed-field addition is NOT proven
end-to-end authentication. Native Java copies its input object,which is not proof
the upstream JavaScript preserved the proof. No mobile source was changed.

Pending user direction: prepare secure attempt-bound callback/mobile-change plan,
or keep this callback on Node until mobile authorization changes are approved.
No new callback route,financial write or production enablement is included in
the independent OTA increment. Full consultation migration remains NOT_CERTIFIED.

Ownership warning: keeping this callback on Node does NOT permit Java to own its
calls. The pinned Node handler ignores Java attempt/owner fences and can append
logs or cancel a Java-owned waitlist. Until callback authorization/attempt binding
and complete routing are verified,keep the WHOLE consultation write family on
Node and Java call execution OFF. No mixed-owner callback strategy is certified.
