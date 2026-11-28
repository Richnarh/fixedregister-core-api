package com.fixedregister.identity.api;

import com.fixedregister.identity.api.AuthRecords.*;
import com.fixedregister.identity.application.MeService;
import com.fixedregister.utils.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.jspecify.annotations.NullMarked;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@NullMarked
@Tag(name = "Me")
@RequestMapping("/me")
public class MeController {
    private final MeService meService;

    public MeController(MeService meService) {
        this.meService = meService;
    }

    @GetMapping
    @Operation(summary = "The signed-in person, organisation, membership and branches")
    public ResponseEntity<ApiResponse<SessionView>> me() {
        return ResponseEntity.ok(ApiResponse.success("Profile retrieved successfully", HttpStatus.OK, meService.me()));
    }

    @PatchMapping
    @Operation(summary = "Update the profile")
    public ResponseEntity<ApiResponse<SessionView>> update(@Valid @RequestBody UpdateProfileRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Profile updated successfully", HttpStatus.OK, meService.updateProfile(request)));
    }

    @GetMapping("/organisations")
    @Operation(summary = "Organisations for the switcher")
    public ResponseEntity<ApiResponse<List<OrganisationChoice>>> organisations() {
        return ResponseEntity.ok(ApiResponse.success("Organisations retrieved successfully", HttpStatus.OK, meService.organisations()));
    }

    @PutMapping("/active-branch")
    @Operation(summary = "Set the branch the person works in")
    public ResponseEntity<ApiResponse<SessionView>> activeBranch(@Valid @RequestBody ActiveBranchRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Active branch saved", HttpStatus.OK, meService.setActiveBranch(request)));
    }

}
