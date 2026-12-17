package com.vedicmeet.appserver.discovery;

import com.vedicmeet.appserver.migration.MigrationWrite;
import com.vedicmeet.appserver.web.ApiResponse;
import org.bson.Document;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Faithful port of rest-apis/modules/waitlist.js (mounted at {@code /waitlist}; gateway strips
 * {@code /api} so the Java prefix is {@code /v2/waitlist}). These are debug/scaffolding endpoints
 * with NO auth middleware — hence no {@code @RequireRole}. Only {@code /add} writes, so only it
 * carries {@code @MigrationWrite}.
 *
 * Node quirks preserved verbatim: {@code /add} ignores the request and inserts a fixed demo entry;
 * {@code /user-list} ignores its query and uses a hardcoded user id; and all three success
 * responses reuse the copy-pasted message {@code 'Waitlist entry added successfully'} while every
 * catch falls back to {@code 'Failed to upload file'}.
 */
@RestController
@RequestMapping("/v2/waitlist")
public class WaitlistDebugController {

    // Module-level demo ids (rest-apis/modules/waitlist.js).
    private static final String[] USERS = {"123456", "234567", "345678", "456789", "567890"};
    private static final String[] CONSULTANTS = {"123456", "234567"};

    private final WaitlistDebugService service;

    public WaitlistDebugController(WaitlistDebugService service) {
        this.service = service;
    }

    @GetMapping("/add")
    @MigrationWrite
    public ApiResponse<?> add() {
        try {
            Document entry = service.addToWaitlist(new Document("user_id", USERS[0])
                    .append("consultant_id", CONSULTANTS[1])
                    .append("requested_time", 250)
                    .append("priority", 1));
            return new ApiResponse<>(true, 200, "Waitlist entry added successfully", entry);
        } catch (RuntimeException error) {
            return new ApiResponse<>(false, 200, message(error), null);
        }
    }

    @GetMapping("/consultant-list")
    public ApiResponse<?> consultantList(
            @RequestParam(name = "consultant_id", required = false) String consultantId) {
        try {
            return new ApiResponse<>(true, 200, "Waitlist entry added successfully",
                    service.getConsultantWaitlist(consultantId));
        } catch (RuntimeException error) {
            return new ApiResponse<>(false, 200, message(error), null);
        }
    }

    @GetMapping("/user-list")
    public ApiResponse<?> userList() {
        try {
            // Node hardcodes the user id and ignores req.query.
            return new ApiResponse<>(true, 200, "Waitlist entry added successfully",
                    service.getUserWaitlists("67d0075268149ceb1304c424"));
        } catch (RuntimeException error) {
            return new ApiResponse<>(false, 200, message(error), null);
        }
    }

    /** error.message || 'Failed to upload file'. */
    private static String message(RuntimeException error) {
        String msg = error.getMessage();
        return (msg == null || msg.isEmpty()) ? "Failed to upload file" : msg;
    }
}
