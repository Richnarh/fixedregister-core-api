package com.pointregister.factory;

import com.pointregister.records.PagedResult;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.regex.Pattern;

public class Pagination<T> {
    private static final Pattern SAFE_SORT_FIELD = Pattern.compile("^[A-Za-z_][A-Za-z0-9_]{0,63}$");

    private final Class<T> entityClass;
    private final CrudService crudService;

    public Pagination(Class<T> entityClass, CrudService crudService) {
        this.entityClass = entityClass;
        this.crudService = crudService;
    }

    /**
     * A page in the 1-based convention: {@code ?page=1} is the first page and {@link PagedResult#page()} is 1-based.
     * Page 0 (Spring's default when no page is sent) is read as the first page.
     */
    public PagedResult<T> getPaged(Pageable pageable, Consumer<QueryBuilder<T>> builderConsumer) {
        List<T> content = getPage(pageable, builderConsumer);
        long total = getCount(builderConsumer);
        int totalPages = (int) Math.ceil((double) total / pageable.getPageSize());
        return new PagedResult<>(content, Math.max(pageable.getPageNumber(), 1), pageable.getPageSize(), total, totalPages);
    }

    public List<T> getPage(Pageable pageable, Consumer<QueryBuilder<T>> builderConsumer) {
        validatePageable(pageable);
        QueryBuilder<T> qb = createQueryBuilder();
        if (builderConsumer != null) {
            builderConsumer.accept(qb);
        }

        // the consumer's ORDER BY wins unless the request asks for a sort (it used to be replaced by createdAt ASC)
        if (pageable.getSort().isSorted() || !qb.hasOrderBy()) applySorting(pageable, qb);
        long offset = (long) (Math.max(pageable.getPageNumber(), 1) - 1) * pageable.getPageSize();
        if (offset > Integer.MAX_VALUE) return List.of();
        return qb
                .setFirstResult((int) offset)
                .setMaxResults(pageable.getPageSize())
                .list();
    }

    public List<T> getPage(Pageable pageable, QueryBuilder<T> builder) {
        validatePageable(pageable);

        QueryBuilder<T> qb = builder != null ? builder : createQueryBuilder();
        applySorting(pageable, qb);
        if (beyondLastRow(pageable)) return List.of();

        return qb
                .setFirstResult((int) pageable.getOffset())
                .setMaxResults(pageable.getPageSize())
                .list();
    }

    public List<T> getSimplePage(Pageable pageable, QueryBuilder<T> qb) {
        validatePageable(pageable);
        applySorting(pageable, qb);
        if (beyondLastRow(pageable)) return List.of();

        return qb
                .setFirstResult((int) pageable.getOffset())
                .setMaxResults(pageable.getPageSize())
                .list();
    }

    /**
     * A page in Spring's 0-based convention (page 0 is the first; {@link PagedResult#page()} echoes the requested
     * number). Ordered by the pageable's sort when it has one, otherwise by the ORDER BY the consumer set, otherwise
     * by {@code createdAt}.
     */
    public PagedResult<T> page(Pageable pageable, Consumer<QueryBuilder<T>> builderConsumer) {
        validatePageable(pageable);
        QueryBuilder<T> qb = createQueryBuilder();
        if (builderConsumer != null) builderConsumer.accept(qb);
        if (pageable.getSort().isSorted() || !qb.hasOrderBy()) applySorting(pageable, qb);
        List<T> content = beyondLastRow(pageable) ? List.of()
                : qb.setFirstResult((int) pageable.getOffset()).setMaxResults(pageable.getPageSize()).list();
        long total = getCount(builderConsumer);
        return result(content, pageable, total);
    }

    /**
     * A 0-based page of a native query ({@link QueryBuilder#sql} or {@code nativeQuery}), each row mapped with
     * {@code mapper}. The SQL carries its own ORDER BY (keep it deterministic, e.g. end with the id); the total
     * comes from {@code SELECT count(*)} over the same SQL.
     */
    public static <R> PagedResult<R> nativePage(QueryBuilder<?> query, Pageable pageable, Function<Row, R> mapper) {
        if (pageable == null || pageable.getPageNumber() < 0 || pageable.getPageSize() < 1) {
            throw new IllegalArgumentException("Page number must be >= 0 and pageSize must be positive");
        }
        long total = query.count();
        List<R> content = total == 0 || beyondLastRow(pageable) ? List.of()
                : query.setFirstResult((int) pageable.getOffset()).setMaxResults(pageable.getPageSize()).list(mapper);
        return result(content, pageable, total);
    }

    /** Up to {@code size} items of a keyset (cursor) list, and whether more follow. */
    public record Slice<R>(List<R> items, boolean hasMore) {}

    /**
     * A keyset (cursor) page of a native query: at most {@code size} rows mapped with {@code mapper}, fetching one
     * extra row to tell whether more follow. The SQL carries its own ORDER BY and cursor condition
     * (e.g. {@code AND id < :before ORDER BY id DESC}); no count query is run.
     */
    public static <R> Slice<R> nativeSlice(QueryBuilder<?> query, int size, Function<Row, R> mapper) {
        if (size < 1) throw new IllegalArgumentException("size must be positive");
        List<R> rows = query.setMaxResults(size + 1).list(mapper);
        return rows.size() > size ? new Slice<>(rows.subList(0, size), true) : new Slice<>(rows, false);
    }

    /** A 0-based page request with the page floored at 0 and the size clamped to 1..maxSize. */
    public static Pageable pageRequest(int page, int size, int maxSize) {
        return PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, Math.max(1, maxSize)));
    }

    /**
     * An offset past {@code Integer.MAX_VALUE} rows (a huge page number): the {@code (int)} cast would wrap negative and
     * JPA would then ignore it, serving the first page under the wrong number. No table here is that big, so it is empty.
     */
    static boolean beyondLastRow(Pageable pageable) {
        return pageable.getOffset() > Integer.MAX_VALUE;
    }

    private static <R> PagedResult<R> result(List<R> content, Pageable pageable, long total) {
        int totalPages = (int) Math.ceil((double) total / pageable.getPageSize());
        return new PagedResult<>(content, pageable.getPageNumber(), pageable.getPageSize(), total, totalPages);
    }

    public long getCount(Consumer<QueryBuilder<T>> builderConsumer) {
        QueryBuilder<T> qb = createQueryBuilder();

        if (builderConsumer != null) {
            builderConsumer.accept(qb);
        }

        return qb.count();
    }

    /**
     * The same page (number, size, count, pages) with other content, e.g. a page of ids from a native query turned
     * into views in one batch. {@code content} must be the page's items in its order.
     */
    public static <R> PagedResult<R> withContent(PagedResult<?> page, List<R> content) {
        return new PagedResult<>(List.copyOf(content), page.page(), page.pageSize(), page.count(), page.totalPages());
    }

    /**
     * A page of a list already in memory and in order: for a view worked out in Java (flags, groupings) over a bounded
     * set of rows. Same shape as the database pages.
     */
    public static <R> PagedResult<R> page(List<R> all, Pageable pageable) {
        if (pageable == null || pageable.getPageNumber() < 0 || pageable.getPageSize() < 1) {
            throw new IllegalArgumentException("Page number must be >= 0 and pageSize must be positive");
        }
        int size = pageable.getPageSize();
        int from = (int) Math.min((long) pageable.getPageNumber() * size, all.size());
        int to = Math.min(from + size, all.size());
        int pages = (all.size() + size - 1) / size;
        return new PagedResult<>(List.copyOf(all.subList(from, to)), pageable.getPageNumber(), size, all.size(), pages);
    }

    public <R> PagedResult<R> map(PagedResult<T> pagedResult, Function<T, R> mapper) {
        List<R> mappedContent = pagedResult.pageResult().stream()
                .map(mapper)
                .toList();
        return new PagedResult<>(mappedContent, pagedResult.page(), pagedResult.pageSize(), pagedResult.count(), pagedResult.totalPages());
    }

    private QueryBuilder<T> createQueryBuilder() {
        return new QueryBuilder<>(crudService.getEm(), entityClass);
    }

    private void applySorting(Pageable pageable, QueryBuilder<T> qb) {
        if (pageable.getSort().isSorted()) {
            boolean first = true;
            for (var order : pageable.getSort()) {
                // The sort property is concatenated into JPQL, so only allow plain field names.
                if (!SAFE_SORT_FIELD.matcher(order.getProperty()).matches()) {
                    throw new IllegalArgumentException("Invalid sort field: " + order.getProperty());
                }
                if (first) {
                    if (order.isDescending()) qb.orderByDesc(order.getProperty()); else qb.orderByAsc(order.getProperty());
                } else {
                    if (order.isDescending()) qb.thenByDesc(order.getProperty()); else qb.thenByAsc(order.getProperty());
                }
                first = false;
            }
        } else {
            qb.orderByAsc("createdAt");
        }
    }

    private void validatePageable(Pageable pageable) {
        if (pageable.getPageNumber() < 0 || pageable.getPageSize() < 1) {
            throw new IllegalArgumentException("Page number must be >= 0 and pageSize must be positive");
        }
    }
}