package com.vedicmeet.appserver.content;

import com.vedicmeet.appserver.admin.AdminGalleryService;
import com.vedicmeet.appserver.security.AuthPrincipal;
import com.vedicmeet.appserver.web.ApiResponse;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Shape tests for the mobile gallery add route (POST /v2/v1/gallery/add), a faithful
 * second mount of the shared Node GalleryService.addGallery. The service logic itself is
 * covered by AdminGalleryServiceTest; these assert the controller wiring: consultantId is
 * ALWAYS the authenticated caller's _id (Node passes req.user), galleryType is forwarded,
 * and the HTTP-200 {success,code,message,result} envelope is preserved (500 raw message on
 * logical failure, matching Node's catch).
 */
class GalleryControllerTest {

    private static final String USER_ID = "507f1f77bcf86cd799439011";

    private final AuthPrincipal principal = new AuthPrincipal(Map.of(
            "role", "consultant", "_id", USER_ID, "phone", "9000000010", "phonePrefix", "91"));
    private GalleryService galleryService;
    private AdminGalleryService adminGalleryService;
    private GalleryController controller;

    @BeforeEach
    void setUp() {
        galleryService = mock(GalleryService.class);
        adminGalleryService = mock(AdminGalleryService.class);
        controller = new GalleryController(galleryService, adminGalleryService);
    }

    @Test
    void addUsesAuthenticatedUserAsConsultantId() {
        Document created = new Document("_id", "g1");
        when(adminGalleryService.addGallery(anyMap(), any())).thenReturn(created);

        ApiResponse<?> response = controller.add(principal, "profile", null);

        assertTrue(response.isSuccess());
        assertEquals(200, response.getCode());
        assertEquals("Gallery added successfully", response.getMessage());
        assertSame(created, response.getResult());

        ArgumentCaptor<Map> captor = ArgumentCaptor.forClass(Map.class);
        verify(adminGalleryService).addGallery(captor.capture(), isNull());
        Map<?, ?> body = captor.getValue();
        assertEquals(USER_ID, body.get("consultantId"));
        assertEquals("profile", body.get("galleryType"));
    }

    @Test
    void addFailureKeepsHttpBodyStyleCode500() {
        when(adminGalleryService.addGallery(anyMap(), any()))
                .thenThrow(new IllegalArgumentException("Image is require"));

        ApiResponse<?> response = controller.add(principal, "profile", null);

        assertFalse(response.isSuccess());
        assertEquals(500, response.getCode());
        assertEquals("Image is require", response.getMessage());
    }
}
