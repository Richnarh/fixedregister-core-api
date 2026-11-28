package com.fixedregister.storage;

import com.fixedregister.exception.ApiError;
import com.fixedregister.utils.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;

/**
 * The local store's signed links (public routes: the signature is the permission). {@code PUT} takes exactly the
 * signed type and at most the signed size; {@code GET} streams the object. Answers 404 to every request when the store
 * is S3, whose links go to the bucket instead.
 */
@RestController
@RequestMapping("/storage/local")
public class LocalStorageController {
    private final ObjectProvider<ObjectStorage> storage;

    public LocalStorageController(ObjectProvider<ObjectStorage> storage) {
        this.storage = storage;
    }

    @PutMapping("/object")
    public ResponseEntity<ApiResponse<Void>> upload(@RequestParam("t") String token, HttpServletRequest request) throws IOException {
        LocalDiskStorage local = local();
        LocalLinks.Link link = local.links().verify(token, Instant.now());
        if (link == null || !"put".equals(link.op())) throw new ApiError(HttpStatus.FORBIDDEN, "This upload link is not valid.", "LINK_INVALID");
        String type = request.getContentType() == null ? "" : request.getContentType().split(";")[0].trim();
        if (!type.equalsIgnoreCase(link.contentType())) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "The file type does not match the upload link.", "CONTENT_TYPE_MISMATCH");
        }
        byte[] body;
        try (InputStream in = request.getInputStream()) {
            body = in.readNBytes((int) Math.min(Integer.MAX_VALUE - 8, link.size() + 1));
        }
        if (body.length != link.size()) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "The file size does not match the upload link.", "SIZE_MISMATCH");
        }
        local.put(link.bucket(), link.key(), body, link.contentType());
        return ResponseEntity.ok(ApiResponse.success("Uploaded", HttpStatus.OK, null));
    }

    @GetMapping("/object")
    public ResponseEntity<byte[]> download(@RequestParam("t") String token) {
        LocalDiskStorage local = local();
        LocalLinks.Link link = local.links().verify(token, Instant.now());
        if (link == null || !"get".equals(link.op())) throw new ApiError(HttpStatus.FORBIDDEN, "This link has expired.", "LINK_INVALID");
        ObjectStorage.StoredObject object = local.get(link.bucket(), link.key())
                .orElseThrow(() -> new ApiError(HttpStatus.NOT_FOUND, "Not found", "NOT_FOUND"));
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(object.contentType()))
                .header(HttpHeaders.CACHE_CONTROL, "private, max-age=300")
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline")
                .body(object.content());
    }

    private LocalDiskStorage local() {
        if (storage.getIfAvailable() instanceof LocalDiskStorage local) return local;
        throw new ApiError(HttpStatus.NOT_FOUND, "Not found", "NOT_FOUND");
    }
}
