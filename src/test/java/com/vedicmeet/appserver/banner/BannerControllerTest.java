package com.vedicmeet.appserver.banner;

import com.vedicmeet.appserver.security.AuthUserService;
import com.vedicmeet.appserver.web.ApiResponse;
import com.vedicmeet.appserver.web.ValidationException;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** GET /v2/v1/banner: Node's userType validation, and only the consultant branch follows the write switch. */
class BannerControllerTest {

    private final BannerService service = mock(BannerService.class);
    private final AuthUserService users = mock(AuthUserService.class);
    private final Document user = new Document("_id", new ObjectId());

    private BannerController controller(boolean writesEnabled) {
        when(users.load(any())).thenReturn(user);
        return new BannerController(service, users, writesEnabled);
    }

    @Test
    void missingUserTypeFailsLikeNodeJoi() {
        ValidationException error = assertThrows(ValidationException.class,
                () -> controller(false).home(null, null, null, new MockHttpServletResponse()));
        assertEquals("\"userType\" is required", error.getMessage());
    }

    @Test
    void unknownUserTypeFailsLikeNodeJoi() {
        ValidationException error = assertThrows(ValidationException.class,
                () -> controller(true).home(null, "admin", null, new MockHttpServletResponse()));
        assertEquals("\"userType\" must be one of [user, cons]", error.getMessage());
    }

    @Test
    void userHomeRunsWithWritesOff() {
        when(service.home("user", "en", user)).thenReturn(Map.of("list", java.util.List.of()));
        MockHttpServletResponse response = new MockHttpServletResponse();

        ApiResponse<?> out = controller(false).home(null, "user", null, response);

        assertTrue(out.isSuccess());
        assertEquals("Banner list fetched successfully", out.getMessage());
        assertNull(response.getHeader(BannerController.WRITE_HEADER));
        verify(service).home("user", "en", user);
    }

    @Test
    void userHomePassesTheDeviceLanguage() {
        when(service.home("user", "hi", user)).thenReturn(Map.of());
        controller(false).home(null, "user", "hi", new MockHttpServletResponse());
        verify(service).home("user", "hi", user);
    }

    @Test
    void consultantHomeStaysGatedWhileWritesAreOff() {
        MockHttpServletResponse response = new MockHttpServletResponse();

        ApiResponse<?> out = controller(false).home(null, "cons", null, response);

        assertFalse(out.isSuccess());
        assertEquals(200, out.getCode());
        assertEquals("Migration write route is disabled", out.getMessage());
        assertEquals("disabled", response.getHeader(BannerController.WRITE_HEADER));
        verify(service, never()).home(anyString(), anyString(), any());
    }

    @Test
    void consultantHomeRunsWhenWritesAreOn() {
        when(service.home("cons", "en", user)).thenReturn(Map.of());
        ApiResponse<?> out = controller(true).home(null, "cons", null, new MockHttpServletResponse());
        assertTrue(out.isSuccess());
        verify(service).home("cons", "en", user);
    }

    @Test
    void serviceErrorsKeepNodeEnvelope() {
        when(service.home("user", "en", user)).thenThrow(new IllegalStateException("boom"));
        ApiResponse<?> out = controller(false).home(null, "user", null, new MockHttpServletResponse());
        assertFalse(out.isSuccess());
        assertEquals(500, out.getCode());
        assertEquals("boom", out.getMessage());
    }
}
