package com.pointregister.asset.api;

import com.pointregister.asset.application.AssetCodeService;
import com.pointregister.asset.application.AssetCodes;
import com.pointregister.asset.application.AssetService;
import com.pointregister.utils.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/** Asset codes: the uniqueness scope, the code patterns, a preview of the next code, and checking a typed one. */
@RestController
@NullMarked
@Tag(name = "Assets")
@RequestMapping("/asset-codes")
public class AssetCodeController {
    private final AssetCodeService codes;
    private final AssetService assets;

    public AssetCodeController(AssetCodeService codes, AssetService assets) {
        this.codes = codes;
        this.assets = assets;
    }

    public record ScopeRequest(AssetCodes.@Nullable Scope scope) {
    }

    /** {@code sectorCode} null for the default pattern; a blank {@code pattern} removes it. */
    public record PatternRequest(@Nullable String sectorCode, @Nullable String pattern) {
    }

    public record GenerateRequest(@Nullable UUID categoryId, @Nullable UUID branchId) {
    }

    @GetMapping("/settings")
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "The uniqueness scope (locked once codes exist) and the code patterns")
    public ResponseEntity<ApiResponse<AssetCodeService.Settings>> settings() {
        return ResponseEntity.ok(ApiResponse.success("Code settings retrieved successfully", HttpStatus.OK, codes.settings()));
    }

    @PutMapping("/scope")
    @PreAuthorize("@access.can('ORG_MANAGE')")
    @Operation(summary = "Set how far codes must be unique: ORGANISATION, SECTOR or BRANCH (only before the first code)")
    public ResponseEntity<ApiResponse<AssetCodeService.Settings>> scope(@RequestBody ScopeRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Code scope saved", HttpStatus.OK, codes.setScope(request.scope())));
    }

    @PutMapping("/patterns")
    @PreAuthorize("@access.can('CATEGORY_MANAGE')")
    @Operation(summary = "Set the code pattern of a sector, or the default (tokens {SECTOR} {BRANCH} {CAT} {YYYY} {YY} {SEQ:n})")
    public ResponseEntity<ApiResponse<AssetCodeService.Settings>> pattern(@RequestBody PatternRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Code pattern saved", HttpStatus.OK,
                codes.setPattern(request.sectorCode(), request.pattern())));
    }

    @PostMapping("/generate")
    @PreAuthorize("@access.can('ASSET_CREATE')")
    @Operation(summary = "The code the next asset of this category (and branch) would get; nothing is reserved")
    public ResponseEntity<ApiResponse<AssetCodeService.Check>> generate(@RequestBody GenerateRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Code generated", HttpStatus.OK,
                assets.previewCode(request.categoryId(), request.branchId())));
    }

    @GetMapping("/check")
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "Whether a typed code fits and is free (?code=&categoryId=&branchId=; &assetId= when editing)")
    public ResponseEntity<ApiResponse<AssetCodeService.Check>> check(@RequestParam(required = false) @Nullable String code,
                                                                     @RequestParam(required = false) @Nullable UUID categoryId,
                                                                     @RequestParam(required = false) @Nullable UUID branchId,
                                                                     @RequestParam(required = false) @Nullable UUID assetId) {
        return ResponseEntity.ok(ApiResponse.success("Code checked", HttpStatus.OK,
                assets.checkCode(code, categoryId, branchId, assetId)));
    }
}
