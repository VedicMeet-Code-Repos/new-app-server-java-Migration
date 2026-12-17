package com.vedicmeet.appserver.content;

import com.vedicmeet.appserver.admin.AdminGalleryService;
import com.vedicmeet.appserver.migration.MigrationWrite;
import com.vedicmeet.appserver.security.AuthPrincipal;
import com.vedicmeet.appserver.security.CurrentUser;
import com.vedicmeet.appserver.security.RequireRole;
import com.vedicmeet.appserver.security.Role;
import com.vedicmeet.appserver.web.ApiResponse;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Port of Node modules/gallery.js: `GET /v1/gallery` (PUBLIC in Node) and the authed
 * `POST /v1/gallery/add` write. The add route is a faithful second mount of the shared
 * Node GalleryService.addGallery (ported as AdminGalleryService.addGallery): Node calls
 * it with req.user, so consultantId is the authenticated caller's _id — admin mounts the
 * SAME method with {_id: body.consultantId}. Gated behind @MigrationWrite (inert by
 * default). Same success/error envelopes as Node.
 */
@RestController
@RequestMapping("/v2/v1/gallery")
public class GalleryController {

    private final GalleryService galleryService;
    private final AdminGalleryService adminGalleryService;

    public GalleryController(GalleryService galleryService, AdminGalleryService adminGalleryService) {
        this.galleryService = galleryService;
        this.adminGalleryService = adminGalleryService;
    }

    @GetMapping
    public ApiResponse<?> list(@RequestParam(required = false) String consultantId,
                               @RequestParam(required = false) Integer page,
                               @RequestParam(required = false) Integer limit,
                               @RequestParam(required = false) String galleryType) {
        try {
            Map<String, Object> result = galleryService.listGalleries(consultantId, page, limit, galleryType);
            return ApiResponse.ok("Gallery list fetched successfully", result);
        } catch (Exception error) {
            return new ApiResponse<>(false, 500, error.getMessage(), Collections.emptyMap());
        }
    }

    /**
     * POST /v2/v1/gallery/add — faithful port of Node modules/gallery.js `POST /add`
     * (authorization-gated). Node passes req.user to the shared GalleryService.addGallery,
     * so the uploader's own _id becomes consultantId. Reuses the already-ported
     * AdminGalleryService.addGallery (Node shares ONE GalleryService across the admin and
     * mobile modules). Only galleryType is a meaningful input field (the service overwrites
     * consultantId/isApprove/imageType and sets image/video from the S3 upload), matching
     * the existing admin port. Inert by default behind @MigrationWrite.
     */
    @PostMapping(value = "/add", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @RequireRole({Role.USER, Role.CONSULTANT})
    @MigrationWrite
    public ApiResponse<?> add(@CurrentUser AuthPrincipal principal,
                              @RequestParam String galleryType,
                              @RequestPart(value = "images", required = false) MultipartFile[] images) {
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("consultantId", principal.getId());
            body.put("galleryType", galleryType);
            Object result = adminGalleryService.addGallery(body, images == null ? null : Arrays.asList(images));
            return ApiResponse.ok("Gallery added successfully", result);
        } catch (Exception error) {
            return new ApiResponse<>(false, 500, error.getMessage(), Collections.emptyMap());
        }
    }
}
