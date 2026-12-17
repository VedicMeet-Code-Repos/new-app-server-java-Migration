package com.vedicmeet.appserver.ecommerce;

import com.vedicmeet.appserver.notification.FcmPushClient;
import com.vedicmeet.appserver.notification.PushNotificationService;
import jakarta.annotation.PostConstruct;
import org.bson.Document;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

/** Default-OFF, post-commit notification delivery; ambiguous FCM delivery is at-least-once. */
@Component
@ConditionalOnProperty(name="vedicmeet.ecommerce.coupon-notification-worker-enabled",havingValue="true")
public class EcommerceCouponNoticeWorker {
    private final EcommerceCouponNoticeStore store;private final EcommerceWalletService owner;private final FcmPushClient fcm;private final PushNotificationService push;
    public EcommerceCouponNoticeWorker(EcommerceCouponNoticeStore store,EcommerceWalletService owner,FcmPushClient fcm,PushNotificationService push){this.store=store;this.owner=owner;this.fcm=fcm;this.push=push;}
    @PostConstruct public void validateActivation(){owner.requireOwnership();if(!fcm.isReadyFor("cons"))throw new IllegalStateException("ECOMMERCE_CONSULTANT_FCM_REVIEW_REQUIRED");}
    @Scheduled(fixedDelayString="${vedicmeet.ecommerce.coupon-notification-poll-ms:1000}")
    public void tick(){try{runOne();}catch(RuntimeException unavailable){org.slf4j.LoggerFactory.getLogger(getClass()).warn("E-commerce coupon notification attempt deferred");}}
    public void runOne(){owner.requireOwnership();if(!fcm.isReadyFor("cons"))return;Document job=store.claim();if(job==null)return;
        try{if(((Number)job.get("attempts")).intValue()>8){store.failed(job);return;}if(!store.stillCredited(job)){store.complete(job,"SUPERSEDED");return;}Set<?> sent=new HashSet<>(job.getList("sent",String.class,List.of()));for(String token:store.tokens(job)){String hash=hash(token);if(sent.contains(hash))continue;store.renew(job);if(!push.sendNotificationAndCons("cons",token,job.getString("message"),EcommerceCartEngine.object(job.get("data")),job.getString("title"),"cons"))throw new IllegalStateException("ECOMMERCE_PUSH_RETRY");store.acknowledge(job,hash);}store.complete(job,"DELIVERED_OR_NO_DEVICES");}catch(RuntimeException failure){store.failed(job);}
    }
    static String hash(String token){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));}catch(java.security.NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}}
}
