package com.vedicmeet.appserver.admin;

import com.vedicmeet.appserver.auth.cache.AuthDocumentCache;
import com.vedicmeet.appserver.auth.service.RegistrationIntegrationService;
import com.vedicmeet.appserver.media.MediaUploadService;
import com.vedicmeet.appserver.security.Role;
import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;

/** Admin profile orchestration: validate/preflight -> S3 -> short Mongo transaction -> cache/push. */
@Service
public class AdminConsultantWriteService {
    private static final Logger log = LoggerFactory.getLogger(AdminConsultantWriteService.class);
    private final AdminConsultantProfileStore store;
    private final MediaUploadService media;
    private final AuthDocumentCache cache;
    private final RegistrationIntegrationService integrations;
    private final boolean enabled;
    private final Clock clock;
    @Autowired
    public AdminConsultantWriteService(AdminConsultantProfileStore store, MediaUploadService media, AuthDocumentCache cache,
            RegistrationIntegrationService integrations, @Value("${vedicmeet.admin-consultant.profile-enabled:false}") boolean enabled) {
        this(store, media, cache, integrations, enabled, Clock.systemUTC());
    }
    AdminConsultantWriteService(AdminConsultantProfileStore store, MediaUploadService media, AuthDocumentCache cache,
            RegistrationIntegrationService integrations, boolean enabled, Clock clock) {
        this.store = store; this.media = media; this.cache = cache; this.integrations = integrations; this.enabled = enabled; this.clock = clock;
    }
    public Document create(Map<String, Object> body, MultipartFile profile) {
        gate(); Map<String, Object> input = body == null ? Map.of() : body;
        AdminConsultantProfileValidator.validate(input, true);
        store.preflight(input, null, true);
        List<String> uploaded = new ArrayList<>(); Document created;
        try {
            String key = upload(profile, uploaded);
            created = store.create(input, key, Date.from(clock.instant()));
        } catch (RuntimeException failed) { reconcile(uploaded, "ADMIN_CONSULTANT_CREATE"); throw failed; }
        try { integrations.consultantRegistered(created, text(input.get("fcmToken"))); }
        catch (RuntimeException notificationFailed) { log.warn("Consultant created; registration notification failed ({})", notificationFailed.getClass().getSimpleName()); }
        return created;
    }
    public Document update(Map<String, Object> body, MultipartFile profile) {
        gate(); Map<String, Object> input = body == null ? Map.of() : body;
        AdminConsultantProfileValidator.validate(input, false);
        Document before = store.existing(text(input.get("consultantId")));
        store.preflight(input, before.getObjectId("_id"), false);
        List<String> uploaded = new ArrayList<>(); Document updated;
        try {
            // Production calls awsUpload twice. Both references are persisted; do not silently
            // collapse them, rename the prefix, or delete the old stored images during migration.
            String image = upload(profile, uploaded), profileImage = upload(profile, uploaded);
            updated = store.update(input, image, profileImage);
        } catch (RuntimeException failed) { reconcile(uploaded, "ADMIN_CONSULTANT_UPDATE"); throw failed; }
        try { cache.invalidate(Role.CONSULTANT, before); cache.invalidate(Role.CONSULTANT, updated); }
        catch (RuntimeException invalidationFailed) { log.warn("Consultant updated; cache invalidation failed ({})", invalidationFailed.getClass().getSimpleName()); }
        return updated;
    }
    private String upload(MultipartFile file, List<String> uploaded) {
        if (file == null) return null;
        String key = media.upload(file, "general"); uploaded.add(key); return key;
    }
    private void reconcile(List<String> keys, String action) {
        try { store.reconcileMedia(keys, action); }
        catch (RuntimeException unavailable) { log.warn("Failed profile write also needs media reconciliation ({})", unavailable.getClass().getSimpleName()); }
    }
    private void gate() { if (!enabled) throw new IllegalStateException("Java admin consultant profile execution is disabled"); }
    private static String text(Object value) { return value == null ? null : value.toString(); }
}
