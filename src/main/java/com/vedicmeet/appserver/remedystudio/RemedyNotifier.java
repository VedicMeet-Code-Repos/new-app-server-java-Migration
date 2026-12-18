package com.vedicmeet.appserver.remedystudio;

import com.vedicmeet.appserver.notification.PushNotificationService;
import com.vedicmeet.appserver.realtime.SocketEventPublisher;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.vedicmeet.appserver.ecommerce.EcommerceValues.first;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.truthy;
import static com.vedicmeet.appserver.remedystudio.RemedyStudioSupport.*;

/**
 * Port of Node {@code _sendPushAndInApp} and {@code notifyRemedyPurchase}: FCM push, in-app notification row and
 * socket events. Every one of these is an outbound effect, so the whole class is a no-op unless
 * {@code vedicmeet.remedy.outbound-enabled=true}. Failures are swallowed exactly as Node swallows them.
 */
@Component
public class RemedyNotifier {
    private static final Logger log = LoggerFactory.getLogger(RemedyNotifier.class);

    private final RemedyStudioStore store;
    private final ObjectProvider<PushNotificationService> push;
    private final ObjectProvider<SocketEventPublisher> sockets;
    private final boolean outbound;

    public RemedyNotifier(RemedyStudioStore store, ObjectProvider<PushNotificationService> push,
                          ObjectProvider<SocketEventPublisher> sockets,
                          @Value("${vedicmeet.remedy.outbound-enabled:false}") boolean outbound) {
        this.store = store;
        this.push = push;
        this.sockets = sockets;
        this.outbound = outbound;
    }

    public boolean outboundEnabled() {
        return outbound;
    }

    public void sendPushAndInApp(String userType, Object recipientId, String title, String body,
                                 Map<String, Object> data, String socketEvent, boolean includeNotification) {
        if (!outbound) return;
        String clean = oidHex(recipientId);
        if (clean == null) return;
        try {
            String collection = "user".equals(userType) ? RemedyStudioStore.USERS : RemedyStudioStore.CONSULTANTS;
            Document doc = store.byId(collection, clean, new Document("device.fcmToken", 1));
            Object tokens = path(doc, "device.fcmToken");
            PushNotificationService pushService = push.getIfAvailable();
            if (pushService != null && tokens instanceof List<?> list) {
                for (Object token : list) {
                    if (token == null || String.valueOf(token).isBlank()) continue;
                    try {
                        pushService.send(userType, String.valueOf(token), title, body, data, null,
                                includeNotification, Map.of());
                    } catch (RuntimeException ignored) {
                        // Node: .catch(() => null)
                    }
                }
            }
            saveNotification(clean, title, body, userType, data);
            SocketEventPublisher publisher = sockets.getIfAvailable();
            if (publisher != null) {
                Map<String, Object> payload = new LinkedHashMap<>();
                payload.put("title", title);
                payload.put("body", body);
                payload.putAll(data);
                publisher.emitToRoom("app", clean, socketEvent == null ? "notification" : socketEvent, payload);
                if (socketEvent != null) publisher.emitToRoom("app", clean, "remedy_order_updated", payload);
            }
        } catch (RuntimeException error) {
            log.warn("remedy notification warn: {}", error.getClass().getSimpleName());
        }
    }

    private void saveNotification(String receiverId, String title, String body, String userType,
                                  Map<String, Object> data) {
        try {
            Date now = new Date();
            store.c(RemedyStudioStore.NOTIFICATIONS).insertOne(new Document("receiverId", new ObjectId(receiverId))
                    .append("message", body).append("title", title).append("userType", userType)
                    .append("senderType", "system").append("type", "other").append("data", new Document(data))
                    .append("isRead", false).append("status", true).append("readByReceiver", new ArrayList<>())
                    .append("adminReceiverId", new ArrayList<>()).append("createdAt", now).append("updatedAt", now)
                    .append("__v", 0));
        } catch (RuntimeException ignored) {
            // Node: saveNotification(...).catch(() => {})
        }
    }

    /** {@code notifyRemedyPurchase}: performer, referrer (when different) and the buyer. */
    public void notifyRemedyPurchase(Document o) {
        if (!outbound || o == null) return;
        String userId = oidHex(o.get("userId"));
        String performerId = oidHex(first(o.get("performerConsultantId"), o.get("referringConsultantId")));
        String referringId = oidHex(o.get("referringConsultantId"));
        Document userDoc = userId == null ? null
                : store.byId(RemedyStudioStore.USERS, userId, RemedyStudioStore.fields("name", "details.name"));
        String customerName = str(first(path(userDoc, "details.name"), userDoc == null ? null : userDoc.get("name"),
                path(o, "devoteeDetails.devoteeName"), "A devotee"));
        String orderNo = str(o.get("orderNo"));
        String titleText = str(first(o.get("title"), "Remedy Service"));
        String orderId = str(o.get("_id"));

        if (performerId != null) {
            String t = "Remedy Booked";
            String b = customerName + " booked your remedy";
            Map<String, Object> data = base("remedy_booked", t, b, "remedy_booked_" + orderId, orderId, orderNo);
            data.put("userId", userId == null ? "" : userId);
            sendPushAndInApp("cons", performerId, t, b, data, "remedy_order_updated", false);
        }
        if (referringId != null && !referringId.equals(performerId)) {
            String t = "Referred Remedy Booked";
            String b = customerName + " booked your remedy";
            sendPushAndInApp("cons", referringId, t, b,
                    base("remedy_referred_booked", t, b, "remedy_booked_" + orderId, orderId, orderNo),
                    "remedy_order_updated", false);
        }
        if (userId != null) {
            String b = "\"" + titleText + "\" (" + orderNo + ") is confirmed. Open Opted Remedies to connect with "
                    + str(first(o.get("performerName"), "your consultant")) + ".";
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("type", "remedy_confirmed");
            data.put("screen", "GeneralRemedies");
            data.put("orderId", orderId);
            data.put("orderNo", orderNo);
            sendPushAndInApp("user", userId, "Remedy Service Confirmed", b, data, "remedy_order_updated", true);
        }
    }

    private static Map<String, Object> base(String type, String title, String body, String notificationId,
                                            String orderId, String orderNo) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("type", type);
        data.put("title", title);
        data.put("body", body);
        data.put("notificationId", notificationId);
        data.put("notificationActions", "view_remedy");
        data.put("screen", "remedy-history");
        data.put("orderId", orderId);
        data.put("orderNo", orderNo);
        return data;
    }
}
