package com.vedicmeet.appserver.web;

import com.vedicmeet.appserver.content.ExploreController;
import com.vedicmeet.appserver.content.ExploreService;
import com.vedicmeet.appserver.content.FeedbackController;
import com.vedicmeet.appserver.content.FeedbackService;
import com.vedicmeet.appserver.content.MeditationController;
import com.vedicmeet.appserver.content.MeditationService;
import com.vedicmeet.appserver.content.TaskRemedyController;
import com.vedicmeet.appserver.content.TaskRemedyService;
import com.vedicmeet.appserver.content.VastuCompassController;
import com.vedicmeet.appserver.content.VastuCompassService;
import com.vedicmeet.appserver.crypto.CryptoService;
import com.vedicmeet.appserver.media.MediaUploadService;
import com.vedicmeet.appserver.security.AuthPrincipal;
import com.vedicmeet.appserver.security.AuthUserService;
import com.vedicmeet.appserver.social.SocialController;
import com.vedicmeet.appserver.social.SocialWriteService;
import com.vedicmeet.appserver.support.SupportController;
import com.vedicmeet.appserver.support.SupportService;
import com.vedicmeet.appserver.user.UserProfileService;
import com.vedicmeet.appserver.user.UserReadsController;
import com.vedicmeet.appserver.user.UserReadsService;
import com.vedicmeet.appserver.user.UserWriteController;
import com.vedicmeet.appserver.user.UserWriteService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.Mockito.mock;

/**
 * Request-validation PARITY with Node's {@code validateRequest(schema)} layer.
 *
 * <p>For every app-called route family that was hardened with {@link JoiValidation}, this test
 * asserts the SAME outcome Node produces:
 * <ul>
 *   <li>a VALID request must NOT raise {@link ValidationException}; and</li>
 *   <li>two INVALID requests must raise {@link ValidationException} carrying the EXACT Joi
 *       message text Node returns (missing / enum / type / empty).</li>
 * </ul>
 *
 * <p>Controllers are instantiated directly with mocked collaborators. The guards run BEFORE any
 * service call, so an invalid request fails at the validation layer without touching business
 * logic and without any migration/execution flag being enabled. A valid request is allowed to
 * fall through into the mocked service (whose return is irrelevant here); {@link #assertValid}
 * only fails if the validation layer wrongly rejects it.
 */
class AppCallsValidationParityTest {

    // ---- helpers -----------------------------------------------------------

    private static Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }

    private static Map<String, String> smap(String... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put(kv[i], kv[i + 1]);
        }
        return m;
    }

    /** Both an invalid request AND the exact Node/Joi message must match. */
    private static void assertRejected(String expectedMessage, Executable invalidCall) {
        ValidationException ex = assertThrows(ValidationException.class, invalidCall);
        assertEquals(expectedMessage, ex.getMessage());
    }

    /**
     * A valid request must clear the validation layer. Downstream failures from mocked services
     * (NPEs, dead-route 500s) are expected and out of scope, so only {@link ValidationException}
     * is treated as a failure here.
     */
    private static void assertValid(Executable validCall) {
        try {
            validCall.execute();
        } catch (ValidationException ex) {
            fail("valid request was wrongly rejected: " + ex.getMessage());
        } catch (Throwable ignored) {
            // mocked collaborators / dead-route 500s — irrelevant to validation parity
        }
    }

    private static AuthPrincipal principal() {
        return mock(AuthPrincipal.class);
    }

    // ---- content: POST /v1/meditation/play_stop ----------------------------

    @Test
    void meditationPlayStop() {
        MeditationController c = new MeditationController(
                mock(MeditationService.class), mock(AuthUserService.class));
        AuthPrincipal p = principal();
        assertRejected("\"meditationMediaId\" is required", () -> c.playStop(p, map()));
        assertRejected("\"playType\" must be one of [play, stop]",
                () -> c.playStop(p, map("meditationMediaId", "m", "playType", "pause")));
        assertValid(() -> c.playStop(p, map("meditationMediaId", "m", "playType", "play")));
    }

    // ---- content: GET /v1/vastu/report -------------------------------------

    @Test
    void vastuReport() {
        VastuCompassController c = new VastuCompassController(
                mock(VastuCompassService.class), mock(AuthUserService.class));
        AuthPrincipal p = principal();
        assertRejected("\"type\" is required", () -> c.report(p, map()));
        assertRejected("\"type\" must be one of [capture, report]",
                () -> c.report(p, map("type", "xyz")));
        assertValid(() -> c.report(p, map("type", "capture", "direction", "north", "vastuTitle", "t")));
    }

    // ---- content: PUT /v1/vastu/bookmark -----------------------------------

    @Test
    void vastuBookmark() {
        VastuCompassController c = new VastuCompassController(
                mock(VastuCompassService.class), mock(AuthUserService.class));
        assertRejected("\"vastuRecordId\" is required", () -> c.bookmark(map()));
        assertRejected("\"status\" must be a boolean",
                () -> c.bookmark(map("vastuRecordId", "r", "status", "maybe")));
        assertValid(() -> c.bookmark(map("vastuRecordId", "r", "status", Boolean.TRUE)));
    }

    // ---- content: POST /v1/feedback/add ------------------------------------

    @Test
    void feedbackAdd() {
        FeedbackController c = new FeedbackController(
                mock(FeedbackService.class), mock(AuthUserService.class));
        AuthPrincipal p = principal();
        assertRejected("\"rating\" is required", () -> c.add(p, map()));
        assertRejected("\"rating\" must be an integer",
                () -> c.add(p, map("rating", 4.5, "review", "x")));
        assertValid(() -> c.add(p, map("rating", 5, "review", "good")));
    }

    // ---- content: POST /v1/task-remedy/add ---------------------------------

    @Test
    void taskRemedyAdd() {
        TaskRemedyController c = new TaskRemedyController(
                mock(TaskRemedyService.class), mock(AuthUserService.class));
        AuthPrincipal p = principal();
        assertRejected("\"title\" is required", () -> c.add(p, map()));
        assertRejected("\"typeOfReminder\" must be one of [task, remedy]",
                () -> c.add(p, map("title", "t", "typeOfReminder", "foo")));
        assertValid(() -> c.add(p, map("title", "t", "typeOfReminder", "task",
                "dates", "2024-01-01", "timings", "10:00")));
    }

    // ---- content: PUT /v1/task-remedy/check_uncheck ------------------------

    @Test
    void taskRemedyCheck() {
        TaskRemedyController c = new TaskRemedyController(
                mock(TaskRemedyService.class), mock(AuthUserService.class));
        AuthPrincipal p = principal();
        assertRejected("\"taskRemedyId\" is required", () -> c.check(p, map()));
        assertRejected("\"status\" must be a number",
                () -> c.check(p, map("taskRemedyId", "t", "timeId", "x", "status", "soon")));
        assertValid(() -> c.check(p, map("taskRemedyId", "t", "timeId", "x", "status", 1)));
    }

    // ---- content: DELETE /v1/task-remedy/delete ----------------------------

    @Test
    void taskRemedyDelete() {
        TaskRemedyController c = new TaskRemedyController(
                mock(TaskRemedyService.class), mock(AuthUserService.class));
        assertRejected("\"taskRemedyId\" is required", () -> c.delete(map()));
        assertRejected("\"taskRemedyId\" is not allowed to be empty",
                () -> c.delete(map("taskRemedyId", "")));
        assertValid(() -> c.delete(map("taskRemedyId", "t")));
    }

    // ---- content: GET /v1/task-remedy/order_task_remedy --------------------

    @Test
    void taskRemedyOrderRemedies() {
        TaskRemedyController c = new TaskRemedyController(
                mock(TaskRemedyService.class), mock(AuthUserService.class));
        AuthPrincipal p = principal();
        assertRejected("\"type\" is required",
                () -> c.orderRemedies(p, null, null, null, null));
        assertRejected("\"type\" must be one of [NOTES, REMEDY]",
                () -> c.orderRemedies(p, "FOO", "c", null, null));
        assertValid(() -> c.orderRemedies(p, "NOTES", "c", null, null));
    }

    // ---- content: POST /v1/explore/action ----------------------------------

    @Test
    void exploreAction() {
        ExploreController c = new ExploreController(
                mock(ExploreService.class), mock(AuthUserService.class), mock(CryptoService.class));
        AuthPrincipal p = principal();
        assertRejected("\"actionType\" is required", () -> c.action(p, map()));
        assertRejected("\"actionType\" must be one of "
                        + "[like, notIntrest, notRecommand, bookmark, comments, reply, commentLike, report, block, blockConsultant]",
                () -> c.action(p, map("actionType", "foo", "exploreId", "e")));
        assertValid(() -> c.action(p, map("actionType", "like", "exploreId", "e")));
        // Node 554e0d9: reason is a free optional string for every action, report included
        assertValid(() -> c.action(p, map("actionType", "report", "exploreId", "e")));
        assertValid(() -> c.action(p, map("actionType", "report", "exploreId", "e", "reason", "Spam")));
    }

    // ---- social: POST /v1/social/follow ------------------------------------

    @Test
    void socialFollow() {
        SocialController c = new SocialController(
                mock(SocialWriteService.class), mock(AuthUserService.class), mock(CryptoService.class));
        AuthPrincipal p = principal();
        // Empty (non-null) body so decode() returns it without an NPE, mirroring Node req.body = {}.
        assertRejected("\"type\" is required", () -> c.follow(p, map()));
        assertRejected("\"type\" must be one of [FOLLOW, COUNT, FOLLOWLIST]",
                () -> c.follow(p, map("type", "XX")));
        assertValid(() -> c.follow(p, map("type", "FOLLOW")));
    }

    // ---- user: GET /v1/user/coupon -----------------------------------------

    @Test
    void userReadsCoupon() {
        UserReadsController c = new UserReadsController(
                mock(UserReadsService.class), mock(AuthUserService.class));
        AuthPrincipal p = principal();
        assertRejected("\"couponType\" is required", () -> c.coupon(p, null, null, null));
        assertRejected("\"couponType\" must be one of [COUPON, PROMOCODE, OFFERS]",
                () -> c.coupon(p, "XX", null, null));
        assertValid(() -> c.coupon(p, "COUPON", null, null));
    }

    // ---- user: POST /v1/user/save/community/message (dead stub) ------------

    @Test
    void userWriteSaveCommunityMessage() {
        UserWriteController c = newUserWriteController();
        assertRejected("\"chatMessageId\" is required", () -> c.saveCommunityMessage(map()));
        assertRejected("\"isSaved\" must be a boolean",
                () -> c.saveCommunityMessage(map("chatMessageId", "c", "isSaved", "yes")));
        assertValid(() -> c.saveCommunityMessage(map("chatMessageId", "c", "isSaved", Boolean.TRUE)));
    }

    // ---- user: PUT /v1/user/save_amount_membership (dead stub) -------------

    @Test
    void userWriteSaveAmountMembership() {
        UserWriteController c = newUserWriteController();
        assertRejected("\"savedAmount\" is required", () -> c.saveAmountMembership(map()));
        assertRejected("\"savedAmount\" must be an integer",
                () -> c.saveAmountMembership(map("savedAmount", 1.5)));
        assertValid(() -> c.saveAmountMembership(map("savedAmount", 100)));
    }

    private static UserWriteController newUserWriteController() {
        return new UserWriteController(
                mock(AuthUserService.class), mock(UserWriteService.class), mock(UserProfileService.class),
                mock(CryptoService.class), mock(MediaUploadService.class), mock(UserReadsService.class));
    }

    // ---- support: GET /v1/support/chat -------------------------------------

    @Test
    void supportChat() {
        SupportController c = newSupportController();
        assertRejected("\"customerSupportQueryId\" is required", () -> c.chat(smap()));
        assertRejected("\"customerSupportQueryId\" is not allowed to be empty",
                () -> c.chat(smap("customerSupportQueryId", "")));
        assertValid(() -> c.chat(smap("customerSupportQueryId", "q")));
    }

    // ---- support: GET /v1/support/consultant/read_list ---------------------

    @Test
    void supportConsultantReadList() {
        SupportController c = newSupportController();
        AuthPrincipal p = principal();
        assertRejected("\"consultantId\" is required", () -> c.consultantReadList(p, smap()));
        assertRejected("\"consultantId\" is not allowed to be empty",
                () -> c.consultantReadList(p, smap("consultantId", "")));
        assertValid(() -> c.consultantReadList(p, smap("consultantId", "c")));
    }

    // ---- support: GET /v1/support/costomer_message_count -------------------

    @Test
    void supportCustomerMessageCount() {
        SupportController c = newSupportController();
        assertRejected("\"consultantId\" is required", () -> c.customerMessageCount(smap()));
        assertRejected("\"consultantId\" is not allowed to be empty",
                () -> c.customerMessageCount(smap("consultantId", "")));
        assertValid(() -> c.customerMessageCount(smap("consultantId", "c")));
    }

    private static SupportController newSupportController() {
        return new SupportController(
                mock(SupportService.class), mock(AuthUserService.class), mock(CryptoService.class), false);
    }
}
