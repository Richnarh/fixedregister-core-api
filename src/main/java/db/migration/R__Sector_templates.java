package db.migration;

import com.pointregister.catalogue.application.SectorTemplateFile;
import com.pointregister.catalogue.application.SectorTemplateFiles;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.*;

/**
 * Loads the sector templates of the repository ({@code src/main/resources/templates/<sector>/v<n>.yaml}) into the
 * global catalogue, as the migration role (the app may only read the catalogue). Repeatable: Flyway runs it again
 * whenever a template file changes ({@link #getChecksum()}).
 * <ul>
 *   <li>Every file must pass the validator ({@link SectorTemplateFile#problems}); one that does not stops the start.</li>
 *   <li>The sector row is created or brought up to date (name, description, order, release, features) from its
 *       latest version.</li>
 *   <li>A version is published once: a new one is inserted with its categories, fields and extras; one already
 *       published must not change (its hash is kept): a change is the next version.</li>
 *   <li>Each sector's highest version is its current template: new organisations start from it, the others are
 *       offered it as an upgrade.</li>
 * </ul>
 */
public class R__Sector_templates extends BaseJavaMigration {

    @Override
    public Integer getChecksum() {
        return SectorTemplateFiles.checksum();
    }

    @Override
    public void migrate(Context context) throws Exception {
        List<SectorTemplateFile.Template> templates = SectorTemplateFiles.load();
        Connection c = context.getConnection();
        Map<String, SectorTemplateFile.Template> latest = new TreeMap<>();
        for (SectorTemplateFile.Template t : templates) {
            latest.merge(t.sector(), t, (a, b) -> a.version() >= b.version() ? a : b);
        }
        for (SectorTemplateFile.Template t : latest.values()) upsertSector(c, t);
        templates.sort(Comparator.comparing(SectorTemplateFile.Template::sector).thenComparingInt(SectorTemplateFile.Template::version));
        for (SectorTemplateFile.Template t : templates) publish(c, t);
        for (String sector : latest.keySet()) makeLatestCurrent(c, sector);
    }

    private static void upsertSector(Connection c, SectorTemplateFile.Template t) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("""
                INSERT INTO sector (id, code, name, description, sort_order, release, features, created_by)
                VALUES (gen_random_uuid(), ?, ?, ?, ?, ?, ?, 'template-loader')
                ON CONFLICT (code) DO UPDATE SET name = EXCLUDED.name, description = EXCLUDED.description,
                    sort_order = EXCLUDED.sort_order, release = EXCLUDED.release, features = EXCLUDED.features,
                    updated_at = now(), updated_by = 'template-loader', version = sector.version + 1""")) {
            s.setString(1, t.sector());
            s.setString(2, t.name());
            s.setString(3, t.description());
            s.setInt(4, t.sortOrder());
            s.setString(5, t.release());
            s.setArray(6, c.createArrayOf("text", t.features().toArray()));
            s.executeUpdate();
        }
    }

    private static void publish(Connection c, SectorTemplateFile.Template t) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("""
                SELECT id, content_hash, CAST(extras AS text) FROM sector_template WHERE sector_code = ? AND template_version = ?""")) {
            s.setString(1, t.sector());
            s.setInt(2, t.version());
            try (ResultSet r = s.executeQuery()) {
                if (r.next()) {
                    UUID published = (UUID) r.getObject(1);
                    String hash = r.getString(2);
                    if (t.hash().equals(hash)) return;
                    // the file changed: what organisations copy (categories, fields, extras) must not have; the sector's
                    // own details (name, description, release, features, order) may, and were brought up to date above
                    if (!publishedContent(c, published, r.getString(3)).equals(content(t))) {
                        throw new IllegalStateException(t.path() + " is published already and its categories, fields or extras changed: "
                                + "put the change in v" + (t.version() + 1) + ".yaml instead");
                    }
                    try (PreparedStatement u = c.prepareStatement("UPDATE sector_template SET content_hash = ?, notes = ? WHERE id = ?")) {
                        u.setString(1, t.hash());
                        u.setString(2, t.notes());
                        u.setObject(3, published);
                        u.executeUpdate();
                    }
                    return;
                }
            }
        }
        UUID template = UUID.randomUUID();
        try (PreparedStatement s = c.prepareStatement("""
                INSERT INTO sector_template (id, sector_code, template_version, is_current, notes, content_hash, extras, created_by)
                VALUES (?, ?, ?, false, ?, ?, CAST(? AS jsonb), 'template-loader')""")) {
            s.setObject(1, template);
            s.setString(2, t.sector());
            s.setInt(3, t.version());
            s.setString(4, t.notes());
            s.setString(5, t.hash());
            s.setString(6, t.extrasJson());
            s.executeUpdate();
        }
        // parents before children (the foreign key names the parent's code)
        try (PreparedStatement s = c.prepareStatement("""
                INSERT INTO template_category (id, template_id, code, parent_code, name, sort_order, created_by)
                VALUES (gen_random_uuid(), ?, ?, ?, ?, ?, 'template-loader')""")) {
            for (SectorTemplateFile.Category cat : t.categories()) {
                s.setObject(1, template);
                s.setString(2, cat.code());
                s.setString(3, cat.parent());
                s.setString(4, cat.name());
                s.setInt(5, cat.sortOrder());
                s.addBatch();
            }
            s.executeBatch();
        }
        try (PreparedStatement s = c.prepareStatement("""
                INSERT INTO template_field (id, template_id, field_key, label, field_type, required, options, unit, validation, help_text,
                                            category_codes, sort_order, tracked, created_by)
                VALUES (gen_random_uuid(), ?, ?, ?, ?, ?, CAST(? AS jsonb), ?, CAST(? AS jsonb), ?, ?, ?, ?, 'template-loader')""")) {
            tools.jackson.databind.json.JsonMapper json = tools.jackson.databind.json.JsonMapper.builder().build();
            for (SectorTemplateFile.Field f : t.fields()) {
                s.setObject(1, template);
                s.setString(2, f.key());
                s.setString(3, f.label());
                s.setString(4, f.type());
                s.setBoolean(5, f.required());
                s.setString(6, json.writeValueAsString(f.options()));
                s.setString(7, f.unit());
                s.setString(8, json.writeValueAsString(f.validation()));
                s.setString(9, f.help());
                s.setArray(10, c.createArrayOf("text", f.categories().toArray()));
                s.setInt(11, f.sortOrder());
                s.setBoolean(12, f.tracked());
                s.addBatch();
            }
            s.executeBatch();
        }
    }

    private static final tools.jackson.databind.json.JsonMapper JSON = tools.jackson.databind.json.JsonMapper.builder().build();

    /** JSON as text with every object's keys sorted, and numbers as plain decimals (1 and 1.0 alike). */
    public static String canonical(tools.jackson.databind.JsonNode n) {
        if (n == null || n.isNull() || n.isMissingNode()) return "null";
        if (n.isObject()) {
            List<String> keys = new ArrayList<>(n.propertyNames());
            Collections.sort(keys);
            StringBuilder b = new StringBuilder("{");
            for (String k : keys) b.append(k).append(':').append(canonical(n.get(k))).append(',');
            return b.append('}').toString();
        }
        if (n.isArray()) {
            StringBuilder b = new StringBuilder("[");
            for (tools.jackson.databind.JsonNode x : n) b.append(canonical(x)).append(',');
            return b.append(']').toString();
        }
        if (n.isNumber()) return n.decimalValue().stripTrailingZeros().toPlainString();
        return n.toString();
    }

    /** What organisations copy from a template, comparable: its categories, fields and extras, each in a fixed order. */
    public static String content(SectorTemplateFile.Template t) {
        List<String> out = new ArrayList<>();
        for (SectorTemplateFile.Category cat : t.categories()) {
            out.add("C|" + cat.code() + "|" + cat.parent() + "|" + cat.name() + "|" + cat.sortOrder());
        }
        for (SectorTemplateFile.Field f : t.fields()) {
            out.add("F|" + f.key() + "|" + f.label() + "|" + f.type() + "|" + f.required() + "|" + canonical(JSON.readTree(JSON.writeValueAsString(f.options())))
                    + "|" + f.unit() + "|" + canonical(JSON.readTree(JSON.writeValueAsString(f.validation()))) + "|" + f.help() + "|" + f.categories() + "|"
                    + f.sortOrder() + "|" + f.tracked());
        }
        Collections.sort(out);
        out.add("X|" + canonical(JSON.readTree(t.extrasJson())));
        return String.join(System.lineSeparator(), out);
    }

    /** The same, read from the catalogue's rows of a published version (JSON compared as trees: jsonb keeps no key order). */
    public static String publishedContent(Connection c, UUID template, String extras) throws SQLException {
        List<String> out = new ArrayList<>();
        try (PreparedStatement s = c.prepareStatement("SELECT code, parent_code, name, sort_order FROM template_category WHERE template_id = ?")) {
            s.setObject(1, template);
            try (ResultSet r = s.executeQuery()) {
                while (r.next()) out.add("C|" + r.getString(1) + "|" + r.getString(2) + "|" + r.getString(3) + "|" + r.getInt(4));
            }
        }
        try (PreparedStatement s = c.prepareStatement("""
                SELECT field_key, label, field_type, required, CAST(options AS text), unit, CAST(validation AS text), help_text,
                       category_codes, sort_order, tracked
                FROM template_field WHERE template_id = ?""")) {
            s.setObject(1, template);
            try (ResultSet r = s.executeQuery()) {
                while (r.next()) {
                    java.sql.Array codes = r.getArray(9);
                    List<Object> list = codes == null ? List.of() : Arrays.asList((Object[]) codes.getArray());
                    out.add("F|" + r.getString(1) + "|" + r.getString(2) + "|" + r.getString(3) + "|" + r.getBoolean(4) + "|"
                            + canonical(JSON.readTree(r.getString(5))) + "|" + r.getString(6) + "|" + canonical(JSON.readTree(r.getString(7))) + "|" + r.getString(8)
                            + "|" + list + "|" + r.getInt(10) + "|" + r.getBoolean(11));
                }
            }
        }
        Collections.sort(out);
        out.add("X|" + canonical(JSON.readTree(extras == null ? "{}" : extras)));
        return String.join(System.lineSeparator(), out);
    }

    private static void makeLatestCurrent(Connection c, String sector) throws SQLException {
        // two steps: the partial unique index allows one current template per sector at any moment
        try (PreparedStatement s = c.prepareStatement("""
                UPDATE sector_template SET is_current = false
                WHERE sector_code = ? AND is_current AND template_version <> (SELECT max(template_version) FROM sector_template WHERE sector_code = ?)""")) {
            s.setString(1, sector);
            s.setString(2, sector);
            s.executeUpdate();
        }
        try (PreparedStatement s = c.prepareStatement("""
                UPDATE sector_template SET is_current = true
                WHERE sector_code = ? AND NOT is_current AND template_version = (SELECT max(template_version) FROM sector_template WHERE sector_code = ?)""")) {
            s.setString(1, sector);
            s.setString(2, sector);
            s.executeUpdate();
        }
    }
}
