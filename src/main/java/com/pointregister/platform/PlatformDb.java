package com.pointregister.platform;

import com.pointregister.exception.ApiError;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.function.Function;

/**
 * The platform console's own connection, as the {@code asset_platform} database role. That role reads and changes
 * only organisation status and verification columns, verification documents, support-grant metadata, platform admins
 * and the platform audit log (V7, V14); row-level security and its grants keep every other tenant table out of reach,
 * whatever the code asks for.
 * <p>
 * Deliberately not a Spring {@code DataSource} bean (that would replace the API's own). Off while
 * {@code platform.datasource.username} is blank: the platform endpoints then answer 503.
 */
@Component
public class PlatformDb {
    private static final Logger log = LoggerFactory.getLogger(PlatformDb.class);

    private final HikariDataSource dataSource;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;

    public PlatformDb(@Value("${platform.datasource.url:${spring.datasource.url}}") String url,
                      @Value("${platform.datasource.username:}") String username,
                      @Value("${platform.datasource.password:}") String password) {
        if (username == null || username.isBlank()) {
            log.info("Platform console is off (platform.datasource.username is not set)");
            this.dataSource = null;
            this.jdbc = null;
            this.tx = null;
            return;
        }
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(url);
        config.setUsername(username);
        config.setPassword(password);
        config.setMaximumPoolSize(4);
        config.setPoolName("platform");
        config.setConnectionInitSql("SET TIME ZONE 'UTC'");
        this.dataSource = new HikariDataSource(config);
        this.jdbc = new JdbcTemplate(dataSource);
        this.tx = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
    }

    public boolean enabled() {
        return dataSource != null;
    }

    /** Runs work in one transaction on the platform connection. */
    public <T> T inTransaction(Function<JdbcTemplate, T> work) {
        if (!enabled()) throw new ApiError(HttpStatus.SERVICE_UNAVAILABLE, "The platform console is not configured.", "PLATFORM_OFF");
        return tx.execute(status -> work.apply(jdbc));
    }

    @PreDestroy
    void close() {
        if (dataSource != null) dataSource.close();
    }
}
