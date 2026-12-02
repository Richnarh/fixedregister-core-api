package com.pointregister.catalogue.application;

import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.CRC32;

/**
 * The sector template files on the classpath ({@code templates/<sector>/v<n>.yaml}), read and checked: what the
 * loader ({@code db.migration.R__Sector_templates}) puts in the catalogue and what the build's validator test reads.
 */
public final class SectorTemplateFiles {
    static final String PATTERN = "classpath*:templates/*/v*.yaml";

    /** A file: its path from {@code templates/}, and its text. */
    public record File(String path, String text) {
    }

    private SectorTemplateFiles() {
    }

    /** Every template file, by path. */
    public static List<File> files() {
        try {
            List<File> out = new ArrayList<>();
            for (Resource r : new PathMatchingResourcePatternResolver().getResources(PATTERN)) {
                String url = r.getURL().toString();
                String path = url.substring(url.lastIndexOf("templates/"));
                try (InputStream in = r.getInputStream()) {
                    out.add(new File(path, new String(in.readAllBytes(), StandardCharsets.UTF_8)));
                }
            }
            out.sort(Comparator.comparing(File::path));
            return out;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Every template, parsed, after the validator; an {@link IllegalStateException} listing every problem otherwise. */
    public static List<SectorTemplateFile.Template> load() {
        List<SectorTemplateFile.Template> out = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (File f : files()) {
            SectorTemplateFile.Template t;
            try {
                t = SectorTemplateFile.parse(f.path(), f.text());
            } catch (RuntimeException e) {
                problems.add(f.path() + ": not YAML (" + e.getMessage() + ")");
                continue;
            }
            problems.addAll(SectorTemplateFile.problems(t, SectorFeatures.KNOWN));
            if (!seen.add(t.sector() + "/" + t.version())) problems.add(f.path() + ": the version is there twice");
            out.add(t);
        }
        // one sector's files agree on what the sector is (the latest version's name and release win)
        if (!problems.isEmpty()) throw new IllegalStateException("Sector templates with problems:\n  " + String.join("\n  ", problems));
        return out;
    }

    /** A checksum of every file (path and text, Unix line ends): Flyway runs the loader again when it changes. */
    public static int checksum() {
        CRC32 crc = new CRC32();
        for (File f : files()) {
            crc.update(f.path().getBytes(StandardCharsets.UTF_8));
            crc.update(f.text().replace("\r\n", "\n").getBytes(StandardCharsets.UTF_8));
        }
        return (int) crc.getValue();
    }
}
