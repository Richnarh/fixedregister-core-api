package com.pointregister.search.api;

import com.pointregister.search.application.GlobalSearch;
import com.pointregister.utils.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** The global search box in the top bar. */
@RestController
@NullMarked
@Tag(name = "Search")
public class SearchController {
    private final GlobalSearch search;

    public SearchController(GlobalSearch search) {
        this.search = search;
    }

    @GetMapping("/search")
    @PreAuthorize("@access.can('ORG_VIEW')")
    @Operation(summary = "Search everything the person may see (?q=, 2 to 100 characters; &branchId=&sector= the switchers; &limit= per kind, "
            + "5 by default): assets (code, tag, earlier codes, name, serial), work orders, movements, transfers, stock-takes, exits, "
            + "locations, branches, members and vendors")
    public ResponseEntity<ApiResponse<GlobalSearch.Results>> search(@RequestParam(defaultValue = "") String q,
                                                                    @RequestParam(required = false) @Nullable UUID branchId,
                                                                    @RequestParam(required = false) @Nullable String sector,
                                                                    @RequestParam(required = false) @Nullable Integer limit) {
        return ResponseEntity.ok(ApiResponse.success("Search results", HttpStatus.OK, search.search(q, branchId, sector, limit)));
    }
}
