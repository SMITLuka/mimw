package com.smit.mimw.tenant;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.datasource.AbstractDataSource;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * DataSource that hands out connections to the database of the company in {@link TenantContext}.
 * One Hikari pool per distinct URL/user/password, created on first use and kept for reuse.
 * Outside a request (or a request without tenant headers) it uses the env settings in environment
 * mode and refuses in Hub mode, because there is no company to connect to.
 * <p>
 * The first connection to a company database creates the MIMV tables / columns that are missing
 * ({@link MimvSchema}). When that fails it is tried again at most once a minute; in between the
 * same {@link MimvSchemaException} is thrown, so Ares shows what the admin has to run.
 */
public class RoutingDataSource extends AbstractDataSource implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(RoutingDataSource.class);

    private final TenantSettingsProvider provider;
    private final Map<String, HikariDataSource> pools = new ConcurrentHashMap<>();

    private static final long SCHEMA_RETRY_MILLIS = 60_000;
    private static final Pattern DATABASE_NAME = Pattern.compile("databaseName=([^;]+)", Pattern.CASE_INSENSITIVE); //$NON-NLS-1$

    /** Pool keys whose MIMV tables are known to be complete. */
    private final Map<String, Boolean> schemaReady = new ConcurrentHashMap<>();
    /** Last failed attempt to create the MIMV tables, per pool key. */
    private final Map<String, SchemaFailure> schemaFailures = new ConcurrentHashMap<>();
    private final Map<String, Object> schemaLocks = new ConcurrentHashMap<>();

    private record SchemaFailure(long at, MimvSchemaException error) {
    }

    public RoutingDataSource(TenantSettingsProvider provider) {
        this.provider = provider;
    }

    @Override
    public Connection getConnection() throws SQLException {
        TenantSettings settings = currentSettings();
        return withSchema(settings, pool(settings).getConnection());
    }

    @Override
    public Connection getConnection(String username, String password) throws SQLException {
        TenantSettings settings = currentSettings();
        return withSchema(settings, pool(settings).getConnection(username, password));
    }

    /** Makes sure the MIMV tables exist in the database of this connection before it is used. */
    private Connection withSchema(TenantSettings settings, Connection con) throws SQLException {
        String key = settings.poolKey();
        if (schemaReady.containsKey(key)) {
            return con;
        }
        try {
            // Ares sends several requests at once when MIMV opens: create the tables only once.
            synchronized (schemaLocks.computeIfAbsent(key, k -> new Object())) {
                if (!schemaReady.containsKey(key)) {
                    SchemaFailure last = schemaFailures.get(key);
                    if (last != null && System.currentTimeMillis() - last.at() < SCHEMA_RETRY_MILLIS) {
                        throw last.error();
                    }
                    try {
                        MimvSchema.ensure(con, databaseOf(settings), settings.datasourceUsername());
                        schemaReady.put(key, Boolean.TRUE);
                        schemaFailures.remove(key);
                    } catch (MimvSchemaException e) {
                        log.error("{}", e.getMessage()); //$NON-NLS-1$
                        schemaFailures.put(key, new SchemaFailure(System.currentTimeMillis(), e));
                        throw e;
                    }
                }
            }
            return con;
        } catch (SQLException | RuntimeException e) {
            con.close();
            throw e;
        }
    }

    private static String databaseOf(TenantSettings settings) {
        String url = settings.datasourceUrl();
        Matcher m = DATABASE_NAME.matcher(url == null ? "" : url); //$NON-NLS-1$
        return m.find() ? m.group(1) : String.valueOf(url);
    }

    private TenantSettings currentSettings() throws SQLException {
        TenantSettings settings = TenantContext.get();
        if (settings != null) {
            return settings;
        }
        if (!provider.isHubEnabled()) {
            return provider.fromEnvironment();
        }
        throw new SQLException("Nema mandatorId/companyId headera — ne znam na čiju bazu se spojiti"); //$NON-NLS-1$
    }

    private HikariDataSource pool(TenantSettings settings) {
        return pools.computeIfAbsent(settings.poolKey(), k -> createPool(settings));
    }

    private HikariDataSource createPool(TenantSettings settings) {
        HikariConfig cfg = new HikariConfig();
        cfg.setPoolName("mimw-" + (pools.size() + 1)); //$NON-NLS-1$
        cfg.setDriverClassName(settings.datasourceDriver());
        cfg.setJdbcUrl(settings.datasourceUrl());
        cfg.setUsername(settings.datasourceUsername());
        cfg.setPassword(settings.datasourcePassword());
        cfg.setConnectionTimeout(60000);
        cfg.setMaximumPoolSize(5);
        cfg.setMinimumIdle(0);
        cfg.setIdleTimeout(300000);
        cfg.setMaxLifetime(600000);
        cfg.setInitializationFailTimeout(-1);
        log.info("Creating connection pool {} for {}", cfg.getPoolName(), settings); //$NON-NLS-1$
        return new HikariDataSource(cfg);
    }

    @Override
    public void close() {
        pools.values().forEach(HikariDataSource::close);
        pools.clear();
    }
}
