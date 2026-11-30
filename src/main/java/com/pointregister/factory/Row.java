package com.pointregister.factory;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.*;

/**
 * One row of a native ({@link QueryBuilder#sql}) or tuple query, read by column label or by position.
 * <p>
 * Labels are matched case-insensitively (Postgres folds unquoted aliases to lower case). The typed getters convert
 * what the JDBC driver hands back (numbers of any width, {@link Timestamp}/{@link Instant}/{@link OffsetDateTime},
 * SQL arrays) into the type asked for, and return {@code null} for a SQL {@code NULL}.
 */
public final class Row {
    private final String[] labels;
    private final Object[] values;
    private final Map<String, Integer> index;

    public Row(String[] labels, Object[] values) {
        this.labels = labels;
        this.values = values;
        this.index = new HashMap<>(labels.length * 2);
        for (int i = 0; i < labels.length; i++) {
            if (labels[i] != null) index.putIfAbsent(labels[i].toLowerCase(Locale.ROOT), i);
        }
    }

    public int size() { return values.length; }

    public List<String> labels() { return Collections.unmodifiableList(Arrays.asList(labels)); }

    public boolean has(String label) { return index.containsKey(label.toLowerCase(Locale.ROOT)); }

    public Object get(int position) { return values[position]; }

    public Object get(String label) {
        Integer i = index.get(label.toLowerCase(Locale.ROOT));
        if (i == null) throw new IllegalArgumentException("No column '" + label + "' in " + Arrays.toString(labels));
        return values[i];
    }

    /** Column values by label, in select order. */
    public Map<String, Object> toMap() {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < labels.length; i++) map.put(labels[i], values[i]);
        return map;
    }

    // ------------------------------------------------------------------ by label
    public String getString(String label) { return toStr(get(label)); }
    public Long getLong(String label) { return toLong(get(label)); }
    public Integer getInt(String label) { return toInt(get(label)); }
    public Double getDouble(String label) { return toDouble(get(label)); }
    public BigDecimal getBigDecimal(String label) { return toBigDecimal(get(label)); }
    public Boolean getBoolean(String label) { return toBoolean(get(label)); }
    public OffsetDateTime getOffsetDateTime(String label) { return toOffsetDateTime(get(label)); }
    public Instant getInstant(String label) { return toInstant(get(label)); }
    public LocalDate getLocalDate(String label) { return toLocalDate(get(label)); }
    public List<String> getStringList(String label) { return toStringList(get(label)); }
    /** 0 for NULL. */
    public long longValue(String label) { Long v = getLong(label); return v == null ? 0L : v; }
    /** 0 for NULL. */
    public int intValue(String label) { Integer v = getInt(label); return v == null ? 0 : v; }
    /** false for NULL. */
    public boolean bool(String label) { return Boolean.TRUE.equals(getBoolean(label)); }

    // ------------------------------------------------------------------ by position (0-based)
    public String getString(int position) { return toStr(get(position)); }
    public Long getLong(int position) { return toLong(get(position)); }
    public Integer getInt(int position) { return toInt(get(position)); }
    public Double getDouble(int position) { return toDouble(get(position)); }
    public BigDecimal getBigDecimal(int position) { return toBigDecimal(get(position)); }
    public Boolean getBoolean(int position) { return toBoolean(get(position)); }
    public OffsetDateTime getOffsetDateTime(int position) { return toOffsetDateTime(get(position)); }
    public Instant getInstant(int position) { return toInstant(get(position)); }
    public LocalDate getLocalDate(int position) { return toLocalDate(get(position)); }
    public List<String> getStringList(int position) { return toStringList(get(position)); }
    public long longValue(int position) { Long v = getLong(position); return v == null ? 0L : v; }
    public int intValue(int position) { Integer v = getInt(position); return v == null ? 0 : v; }
    public boolean bool(int position) { return Boolean.TRUE.equals(getBoolean(position)); }

    @Override
    public String toString() { return toMap().toString(); }

    // ------------------------------------------------------------------ conversions
    public static String toStr(Object v) {
        if (v == null) return null;
        if (v instanceof Character c) return String.valueOf(c);
        return v.toString();
    }

    public static Long toLong(Object v) {
        if (v == null) return null;
        if (v instanceof Number n) return n.longValue();
        return Long.parseLong(v.toString());
    }

    public static Integer toInt(Object v) {
        if (v == null) return null;
        if (v instanceof Number n) return n.intValue();
        return Integer.parseInt(v.toString());
    }

    public static Double toDouble(Object v) {
        if (v == null) return null;
        if (v instanceof Number n) return n.doubleValue();
        return Double.parseDouble(v.toString());
    }

    public static BigDecimal toBigDecimal(Object v) {
        if (v == null) return null;
        if (v instanceof BigDecimal b) return b;
        if (v instanceof Long || v instanceof Integer || v instanceof Short) return BigDecimal.valueOf(((Number) v).longValue());
        if (v instanceof Number n) return new BigDecimal(n.toString());
        return new BigDecimal(v.toString());
    }

    public static Boolean toBoolean(Object v) {
        if (v == null) return null;
        if (v instanceof Boolean b) return b;
        if (v instanceof Number n) return n.intValue() != 0;
        return Boolean.parseBoolean(v.toString());
    }

    public static OffsetDateTime toOffsetDateTime(Object v) {
        if (v == null) return null;
        if (v instanceof OffsetDateTime o) return o;
        if (v instanceof Instant i) return i.atOffset(ZoneOffset.UTC);
        if (v instanceof ZonedDateTime z) return z.toOffsetDateTime();
        if (v instanceof Timestamp t) return t.toInstant().atOffset(ZoneOffset.UTC);
        if (v instanceof LocalDateTime l) return l.atOffset(ZoneOffset.UTC);
        if (v instanceof LocalDate d) return d.atStartOfDay().atOffset(ZoneOffset.UTC);
        // java.sql.Date.toInstant() throws; a date column is midnight UTC (the app's zone, Africa/Accra, is UTC+0)
        if (v instanceof java.sql.Date d) return d.toLocalDate().atStartOfDay().atOffset(ZoneOffset.UTC);
        if (v instanceof java.util.Date d) return d.toInstant().atOffset(ZoneOffset.UTC);
        return OffsetDateTime.parse(v.toString());
    }

    public static Instant toInstant(Object v) {
        OffsetDateTime o = toOffsetDateTime(v);
        return o == null ? null : o.toInstant();
    }

    public static LocalDate toLocalDate(Object v) {
        if (v == null) return null;
        if (v instanceof LocalDate d) return d;
        if (v instanceof java.sql.Date d) return d.toLocalDate();
        if (v instanceof LocalDateTime l) return l.toLocalDate();
        if (v instanceof OffsetDateTime || v instanceof Instant || v instanceof Timestamp || v instanceof ZonedDateTime) {
            return toOffsetDateTime(v).toLocalDate();
        }
        return LocalDate.parse(v.toString());
    }

    public static List<String> toStringList(Object v) {
        if (v == null) return null;
        Object array = v;
        if (v instanceof java.sql.Array sqlArray) {
            try {
                array = sqlArray.getArray();
            } catch (java.sql.SQLException e) {
                throw new IllegalStateException("Could not read SQL array", e);
            }
        }
        if (array instanceof Object[] items) {
            List<String> out = new ArrayList<>(items.length);
            for (Object item : items) out.add(toStr(item));
            return out;
        }
        if (array instanceof Collection<?> items) {
            return items.stream().map(Row::toStr).toList();
        }
        return List.of(toStr(array));
    }
}
