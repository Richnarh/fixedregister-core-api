package com.pointregister.report.application;

import net.sf.jasperreports.engine.JasperCompileManager;
import net.sf.jasperreports.engine.design.JasperDesign;
import net.sf.jasperreports.engine.util.JRSaver;
import net.sf.jasperreports.engine.xml.JRXmlWriter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/**
 * Developer tool, not a regular test: writes every report design ({@link ReportDesigns#all()}) to
 * src/main/resources/reports as a .jrxml (to open in Jaspersoft Studio) and compiles it to the .jasper the app loads.
 * Run after changing {@link ReportLayouts} or {@link ReportDesigns}:
 * <pre>./mvnw test -Dtest=ReportDesignTool -Dpointregister.designReports=true</pre>
 * {@code ReportDesignsTest} fails while the committed designs are out of date.
 */
@EnabledIfSystemProperty(named = "pointregister.designReports", matches = "true")
class ReportDesignTool {

    @Test
    void writeAndCompileEveryDesign() throws Exception {
        Path dir = Path.of("src/main/resources/reports");
        Files.createDirectories(dir);
        for (Map.Entry<String, JasperDesign> e : ReportDesigns.all().entrySet()) {
            Files.writeString(dir.resolve(e.getKey() + ".jrxml"), JRXmlWriter.writeReport(e.getValue(), "UTF-8"), StandardCharsets.UTF_8);
            JRSaver.saveObject(JasperCompileManager.compileReport(e.getValue()), dir.resolve(e.getKey() + ".jasper").toFile());
            System.out.println("designed " + e.getKey());
        }
    }
}
