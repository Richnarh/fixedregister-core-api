package com.pointregister.finance.api;

import com.pointregister.access.application.AccessService;
import com.pointregister.exception.ApiError;
import com.pointregister.factory.Pagination;
import com.pointregister.finance.application.*;
import com.pointregister.finance.domain.DepreciationLine;
import com.pointregister.records.PagedResult;
import com.pointregister.utils.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Finance: settings, the books, value adjustments, depreciation runs, tax pools, the account mapping and journal exports. */
@RestController
@NullMarked
@Tag(name = "Finance")
public class FinanceController {
    private static final int MAX_PAGE_SIZE = 200;

    private final FinanceSettingsService settings;
    private final FinanceBooks books;
    private final ValueAdjustmentService adjustments;
    private final DepreciationRunService runs;
    private final TaxPoolService pools;
    private final GeneralLedgerService gl;
    private final AccessService access;

    public FinanceController(FinanceSettingsService settings, FinanceBooks books, ValueAdjustmentService adjustments, DepreciationRunService runs,
                             TaxPoolService pools, GeneralLedgerService gl, AccessService access) {
        this.settings = settings;
        this.books = books;
        this.adjustments = adjustments;
        this.runs = runs;
        this.pools = pools;
        this.gl = gl;
        this.access = access;
    }

    // ---- settings and books

    @GetMapping("/finance/settings")
    @PreAuthorize("@access.can('FINANCE_VIEW')")
    @Operation(summary = "Framework, financial year start, capitalisation threshold, convention, currency, four-eyes posting, tax options")
    public ResponseEntity<ApiResponse<FinanceSettingsService.SettingsView>> settings() {
        return ResponseEntity.ok(ApiResponse.success("Settings retrieved successfully", HttpStatus.OK, settings.settings()));
    }

    @PutMapping("/finance/settings")
    @PreAuthorize("@access.can('FINANCE_SETTINGS')")
    @Operation(summary = "Change the finance settings (send the version read; -1 before the first save)")
    public ResponseEntity<ApiResponse<FinanceSettingsService.SettingsView>> updateSettings(@RequestBody FinanceSettingsService.SettingsChange request) {
        return ResponseEntity.ok(ApiResponse.success("Settings saved", HttpStatus.OK, settings.update(request)));
    }

    @GetMapping("/finance/books")
    @PreAuthorize("@access.can('FINANCE_VIEW')")
    @Operation(summary = "The accounting book and the tax book")
    public ResponseEntity<ApiResponse<List<FinanceBooks.BookView>>> books() {
        return ResponseEntity.ok(ApiResponse.success("Books retrieved successfully", HttpStatus.OK, books.books()));
    }

    @GetMapping("/finance/category-defaults")
    @PreAuthorize("@access.can('FINANCE_VIEW')")
    @Operation(summary = "Each category's finance defaults (method, life, residual %, GRA class, measurement)")
    public ResponseEntity<ApiResponse<List<FinanceBooks.CategoryDefaults>>> categoryDefaults() {
        return ResponseEntity.ok(ApiResponse.success("Defaults retrieved successfully", HttpStatus.OK, books.categoryDefaults()));
    }

    @PutMapping("/finance/category-defaults/{categoryId}")
    @PreAuthorize("@access.can('FINANCE_SETTINGS')")
    @Operation(summary = "Set a category's finance defaults (version -1 for the first save); new assets start from them")
    public ResponseEntity<ApiResponse<FinanceBooks.CategoryDefaults>> saveCategoryDefaults(@PathVariable UUID categoryId,
                                                                                         @RequestBody FinanceBooks.CategoryDefaults request) {
        return ResponseEntity.ok(ApiResponse.success("Defaults saved", HttpStatus.OK, books.saveDefaults(categoryId, request)));
    }

    @GetMapping("/assets/{id}/books")
    @PreAuthorize("@access.can('FINANCE_VIEW')")
    @Operation(summary = "The asset's Finance tab: both books side by side")
    public ResponseEntity<ApiResponse<List<FinanceBooks.AssetBookView>>> assetBooks(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Books retrieved successfully", HttpStatus.OK, books.assetBooks(id)));
    }

    @PatchMapping("/assets/{id}/books/{bookId}")
    @PreAuthorize("@access.can('VALUE_ADJUST')")
    @Operation(summary = "Override the asset's book (with a reason); once depreciated, values change by value adjustments")
    public ResponseEntity<ApiResponse<FinanceBooks.AssetBookView>> updateAssetBook(@PathVariable UUID id, @PathVariable UUID bookId,
                                                                                @RequestBody FinanceBooks.BookChange request) {
        return ResponseEntity.ok(ApiResponse.success("Book updated", HttpStatus.OK, books.update(id, bookId, request)));
    }

    // ---- value adjustments

    @GetMapping("/assets/{id}/value-adjustments")
    @PreAuthorize("@access.can('FINANCE_VIEW')")
    @Operation(summary = "The asset's value adjustment history, newest first")
    public ResponseEntity<ApiResponse<List<ValueAdjustmentService.AdjustmentView>>> adjustments(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Adjustments retrieved successfully", HttpStatus.OK, adjustments.list(id)));
    }

    @PostMapping("/assets/{id}/value-adjustments")
    @PreAuthorize("@access.can('VALUE_ADJUST')")
    @Operation(summary = "An addition, revaluation, impairment, impairment reversal or estimate change, with a reason and evidence")
    public ResponseEntity<ApiResponse<ValueAdjustmentService.AdjustmentView>> adjust(@PathVariable UUID id,
                                                                                  @RequestBody ValueAdjustmentService.Adjustment request) {
        return new ResponseEntity<>(ApiResponse.success("Adjustment recorded", HttpStatus.CREATED, adjustments.adjust(id, request)), HttpStatus.CREATED);
    }

    // ---- depreciation runs

    @GetMapping("/depreciation-runs")
    @PreAuthorize("@access.can('FINANCE_VIEW')")
    @Operation(summary = "Runs, newest month first (?bookId=&year=&page=&size=)")
    public ResponseEntity<ApiResponse<PagedResult<DepreciationRunService.RunView>>> runs(@RequestParam(required = false) @Nullable UUID bookId,
            @RequestParam(required = false) @Nullable Integer year, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size) {
        return ResponseEntity.ok(ApiResponse.success("Runs retrieved successfully", HttpStatus.OK,
                runs.list(bookId, year, Pagination.pageRequest(page, size, MAX_PAGE_SIZE))));
    }

    @PostMapping("/depreciation-runs")
    @PreAuthorize("@access.can('DEPRECIATION_RUN')")
    @Operation(summary = "Draft (or draft again) a month's run of the accounting book {year, month, bookId?}")
    public ResponseEntity<ApiResponse<DepreciationRunService.RunView>> draft(@RequestBody DepreciationRunService.NewRun request) {
        return new ResponseEntity<>(ApiResponse.success("Run drafted", HttpStatus.CREATED, runs.draft(request)), HttpStatus.CREATED);
    }

    @GetMapping("/depreciation-runs/{id}")
    @PreAuthorize("@access.can('FINANCE_VIEW')")
    @Operation(summary = "A run")
    public ResponseEntity<ApiResponse<DepreciationRunService.RunView>> run(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Run retrieved successfully", HttpStatus.OK, runs.get(id)));
    }

    @GetMapping("/depreciation-runs/{id}/lines")
    @PreAuthorize("@access.can('FINANCE_VIEW')")
    @Operation(summary = "A run's lines by asset code (?kind=REGULAR|CATCH_UP|FINAL&branchId=&page=&size=)")
    public ResponseEntity<ApiResponse<PagedResult<DepreciationRunService.LineView>>> lines(@PathVariable UUID id,
            @RequestParam(required = false) DepreciationLine.@Nullable Kind kind, @RequestParam(required = false) @Nullable UUID branchId,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size) {
        return ResponseEntity.ok(ApiResponse.success("Lines retrieved successfully", HttpStatus.OK,
                runs.lines(id, kind, branchId, Pagination.pageRequest(page, size, MAX_PAGE_SIZE))));
    }

    @PostMapping("/depreciation-runs/{id}/review")
    @PreAuthorize("@access.can('DEPRECIATION_RUN')")
    @Operation(summary = "Mark the draft reviewed")
    public ResponseEntity<ApiResponse<DepreciationRunService.RunView>> review(@PathVariable UUID id, @RequestBody DepreciationRunService.Step request) {
        return ResponseEntity.ok(ApiResponse.success("Run reviewed", HttpStatus.OK, runs.review(id, request)));
    }

    @PostMapping("/depreciation-runs/{id}/post")
    @PreAuthorize("@access.can('DEPRECIATION_POST')")
    @Operation(summary = "Post the reviewed run: the books move on, the month closes, the journal is written")
    public ResponseEntity<ApiResponse<DepreciationRunService.RunView>> post(@PathVariable UUID id, @RequestBody DepreciationRunService.Step request) {
        return ResponseEntity.ok(ApiResponse.success("Run posted", HttpStatus.OK, runs.post(id, request)));
    }

    @PostMapping("/depreciation-runs/{id}/reverse")
    @PreAuthorize("@access.can('DEPRECIATION_POST')")
    @Operation(summary = "Reverse the latest posted run, with the reason (note)")
    public ResponseEntity<ApiResponse<DepreciationRunService.RunView>> reverse(@PathVariable UUID id, @RequestBody DepreciationRunService.Step request) {
        return ResponseEntity.ok(ApiResponse.success("Run reversed", HttpStatus.OK, runs.reverse(id, request)));
    }

    @GetMapping("/periods")
    @PreAuthorize("@access.can('FINANCE_VIEW')")
    @Operation(summary = "Open and closed months (?bookId=)")
    public ResponseEntity<ApiResponse<List<DepreciationRunService.PeriodView>>> periods(@RequestParam(required = false) @Nullable UUID bookId) {
        return ResponseEntity.ok(ApiResponse.success("Periods retrieved successfully", HttpStatus.OK, runs.periods(bookId)));
    }

    // ---- tax pools

    @GetMapping("/tax/pools")
    @PreAuthorize("@access.can('FINANCE_VIEW')")
    @Operation(summary = "GRA pools with their rate, assets and years")
    public ResponseEntity<ApiResponse<List<TaxPoolService.PoolView>>> pools() {
        return ResponseEntity.ok(ApiResponse.success("Pools retrieved successfully", HttpStatus.OK, pools.pools()));
    }

    @PostMapping("/tax/pools")
    @PreAuthorize("@access.can('FINANCE_SETTINGS')")
    @Operation(summary = "A pool of its own for a mining or petroleum operation {graClass, operation}")
    public ResponseEntity<ApiResponse<TaxPoolService.PoolView>> createPool(@RequestBody TaxPoolService.NewPool request) {
        return new ResponseEntity<>(ApiResponse.success("Pool created", HttpStatus.CREATED, pools.create(request)), HttpStatus.CREATED);
    }

    @PostMapping("/tax/pools/{id}/years/{year}")
    @PreAuthorize("@access.can('DEPRECIATION_RUN')")
    @Operation(summary = "Compute a year of assessment (a draft; finalise: true locks it, which needs DEPRECIATION_POST)")
    public ResponseEntity<ApiResponse<TaxPoolService.YearView>> computeYear(@PathVariable UUID id, @PathVariable int year,
                                                                          @RequestBody TaxPoolService.Compute request) {
        if (Boolean.TRUE.equals(request.finalise()) && !access.can("DEPRECIATION_POST")) {
            throw new ApiError(HttpStatus.FORBIDDEN, "Finalising a year needs the right to post.", "ACCESS_DENIED");
        }
        return ResponseEntity.ok(ApiResponse.success("Year computed", HttpStatus.OK, pools.compute(id, year, request)));
    }

    // ---- general ledger

    @GetMapping("/finance/gl-mapping")
    @PreAuthorize("@access.can('FINANCE_VIEW')")
    @Operation(summary = "The account mapping: the default, then per category; cost centres by branch")
    public ResponseEntity<ApiResponse<List<GeneralLedgerService.Mapping>>> mappings() {
        return ResponseEntity.ok(ApiResponse.success("Mapping retrieved successfully", HttpStatus.OK, gl.mappings()));
    }

    @PutMapping("/finance/gl-mapping")
    @PreAuthorize("@access.can('FINANCE_SETTINGS')")
    @Operation(summary = "Save one mapping (no categoryId: the default; version -1 for a new one)")
    public ResponseEntity<ApiResponse<GeneralLedgerService.Mapping>> saveMapping(@RequestBody GeneralLedgerService.Mapping request) {
        return ResponseEntity.ok(ApiResponse.success("Mapping saved", HttpStatus.OK, gl.save(request)));
    }

    @GetMapping("/finance/journal")
    @PreAuthorize("@access.can('FINANCE_VIEW')")
    @Operation(summary = "Journal lines (?from=&to=&status=unexported|exported|all&page=&size=)")
    public ResponseEntity<ApiResponse<PagedResult<GeneralLedgerService.LineView>>> journal(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate to,
            @RequestParam(defaultValue = "unexported") String status, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        return ResponseEntity.ok(ApiResponse.success("Journal retrieved successfully", HttpStatus.OK,
                gl.journal(from, to, status, Pagination.pageRequest(page, size, MAX_PAGE_SIZE))));
    }

    @PostMapping("/finance/journal-exports")
    @PreAuthorize("@access.can('GL_EXPORT')")
    @Operation(summary = "Export the unexported lines of a period as a numbered CSV {from, to}")
    public ResponseEntity<ApiResponse<GeneralLedgerService.ExportView>> export(@RequestBody GeneralLedgerService.NewExport request) {
        return new ResponseEntity<>(ApiResponse.success("Journal exported", HttpStatus.CREATED, gl.export(request)), HttpStatus.CREATED);
    }

    @GetMapping("/finance/journal-exports")
    @PreAuthorize("@access.can('FINANCE_VIEW')")
    @Operation(summary = "Export history, newest first")
    public ResponseEntity<ApiResponse<List<GeneralLedgerService.ExportView>>> exports() {
        return ResponseEntity.ok(ApiResponse.success("Exports retrieved successfully", HttpStatus.OK, gl.exports()));
    }

    @GetMapping("/finance/journal-exports/{id}")
    @PreAuthorize("@access.can('GL_EXPORT')")
    @Operation(summary = "An export with a short-lived download link")
    public ResponseEntity<ApiResponse<GeneralLedgerService.ExportView>> exportFile(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Export retrieved successfully", HttpStatus.OK, gl.exportFile(id)));
    }
}
