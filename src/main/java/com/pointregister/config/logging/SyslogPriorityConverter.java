package com.pointregister.config.logging;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.pattern.ClassicConverter;
import ch.qos.logback.classic.spi.ILoggingEvent;

/**
 * Writes the syslog priority prefix ({@code <3>} error, {@code <4>} warning, {@code <6>} info, {@code <7>} debug and
 * trace) that systemd reads from a service's stdout ({@code SyslogLevelPrefix=}, on by default), so journald stores
 * each line with its real priority and {@code journalctl -p warning} works.
 */
public class SyslogPriorityConverter extends ClassicConverter {
    @Override
    public String convert(ILoggingEvent event) {
        int level = event.getLevel().toInt();
        if (level >= Level.ERROR_INT) return "<3>";
        if (level >= Level.WARN_INT) return "<4>";
        if (level >= Level.INFO_INT) return "<6>";
        return "<7>";
    }
}
