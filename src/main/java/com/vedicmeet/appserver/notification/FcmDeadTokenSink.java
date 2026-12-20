package com.vedicmeet.appserver.notification;

/**
 * Node 599ff96: an FCM token that fails an incoming-call push with
 * messaging/registration-token-not-registered or messaging/invalid-registration-token is removed
 * from the consultant (device.fcmToken $pull) so it is not retried on every call.
 */
public interface FcmDeadTokenSink {
    void consultantTokenDead(String token);
}
