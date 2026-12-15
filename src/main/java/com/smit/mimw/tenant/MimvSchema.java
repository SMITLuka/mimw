package com.smit.mimw.tenant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.StringJoiner;

/**
 * The MIMV tables in the Pantheon database of a company: MIMV_POSTAVKE, MIMV_ZAGLAVLJE and MIMV_DETALJ.
 * <p>
 * {@link #ensure} creates a table that does not exist and adds a nullable column that a table created
 * by an older script does not have yet (e.g. DATUM_SLANJA / DATUM_KREIRANJA), so a company whose
 * database never got the MIMV scripts works on the first start of MIMV in Ares.
 * Column types match the tables created by the PPMVPROGRAM scripts.
 * <p>
 * When nothing is missing only OBJECT_ID / COL_LENGTH are read, so the SQL user needs no extra rights.
 * Creating or altering needs CREATE TABLE and ALTER / REFERENCES on schema dbo, see {@link MimvSchemaException}.
 */
public final class MimvSchema {

    private static final Logger log = LoggerFactory.getLogger(MimvSchema.class);

    private record Column(String name, String type, boolean notNull, String defaultValue) {

        static Column key(String name, String type) {
            return new Column(name, type, true, null);
        }

        static Column of(String name, String type) {
            return new Column(name, type, false, null);
        }

        String definition() {
            return "[" + name + "] " + type + (notNull ? " NOT NULL" : " NULL") //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
                    + (defaultValue != null ? " DEFAULT " + defaultValue : ""); //$NON-NLS-1$ //$NON-NLS-2$
        }
    }

    private record Table(String name, List<Column> columns, String primaryKeyName, List<String> primaryKey,
                         String foreignKeyName, String referencedTable, List<String> foreignKey) {

        String createSql() {
            StringJoiner body = new StringJoiner(",\n    "); //$NON-NLS-1$
            columns.forEach(c -> body.add(c.definition()));
            body.add("CONSTRAINT [" + primaryKeyName + "] PRIMARY KEY (" + String.join(", ", primaryKey) + ")"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
            if (foreignKeyName != null) {
                String cols = String.join(", ", foreignKey); //$NON-NLS-1$
                body.add("CONSTRAINT [" + foreignKeyName + "] FOREIGN KEY (" + cols + ") REFERENCES dbo." //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
                        + referencedTable + " (" + cols + ")"); //$NON-NLS-1$ //$NON-NLS-2$
            }
            return "CREATE TABLE dbo." + name + " (\n    " + body + "\n)"; //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
        }
    }

    private static final List<String> FORM_KEY = List.of(
            "OIB_OBVEZNIKA", "DATUM_PP", "SIFRA_OBRASCA_PP", "REDNI_BROJ_PP", "REDNI_BROJ_PP_PROM"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$ //$NON-NLS-5$

    private static List<Column> formKeyColumns() {
        return List.of(
                Column.key("OIB_OBVEZNIKA", "varchar(11)"), //$NON-NLS-1$ //$NON-NLS-2$
                Column.key("DATUM_PP", "decimal(8,0)"), //$NON-NLS-1$ //$NON-NLS-2$
                Column.key("SIFRA_OBRASCA_PP", "varchar(3)"), //$NON-NLS-1$ //$NON-NLS-2$
                Column.key("REDNI_BROJ_PP", "decimal(2,0)"), //$NON-NLS-1$ //$NON-NLS-2$
                Column.key("REDNI_BROJ_PP_PROM", "decimal(3,0)")); //$NON-NLS-1$ //$NON-NLS-2$
    }

    private static List<Column> concat(List<Column> a, List<Column> b) {
        List<Column> all = new ArrayList<>(a);
        all.addAll(b);
        return List.copyOf(all);
    }

    static final Table POSTAVKE = new Table("MIMV_POSTAVKE", List.of( //$NON-NLS-1$
            Column.key("OIB_OBVEZNIKA", "varchar(11)"), //$NON-NLS-1$ //$NON-NLS-2$
            new Column("MV01_PROIZVOĐAČ", "bit", true, "0"), //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
            new Column("MV02_TRGOVAC_NOVIM", "bit", true, "0"), //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
            new Column("MV03_TRGOVAC_RABLJENIM", "bit", true, "0"), //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
            Column.of("EMAIL_ADRESA", "varchar(80)"), //$NON-NLS-1$ //$NON-NLS-2$
            Column.of("CARINSKI_URED", "varchar(6)"), //$NON-NLS-1$ //$NON-NLS-2$
            Column.of("CARINSKI_URED_OPIS", "varchar(50)")), //$NON-NLS-1$ //$NON-NLS-2$
            "PK_MIMV_ODABRANI_TIPOVI_OBVEZNIKA", List.of("OIB_OBVEZNIKA"), null, null, null); //$NON-NLS-1$ //$NON-NLS-2$

    static final Table ZAGLAVLJE = new Table("MIMV_ZAGLAVLJE", concat(formKeyColumns(), List.of( //$NON-NLS-1$
            Column.of("IDENTIFIKATOR", "varchar(35)"), //$NON-NLS-1$ //$NON-NLS-2$
            Column.of("AKCIJA_PP", "varchar(1)"), //$NON-NLS-1$ //$NON-NLS-2$
            Column.of("RAZDOBLJE_OD", "decimal(8,0)"), //$NON-NLS-1$ //$NON-NLS-2$
            Column.of("RAZDOBLJE_DO", "decimal(8,0)"), //$NON-NLS-1$ //$NON-NLS-2$
            Column.of("CARINSKI_URED", "varchar(6)"), //$NON-NLS-1$ //$NON-NLS-2$
            Column.of("CARINSKI_URED_OPIS", "varchar(50)"), //$NON-NLS-1$ //$NON-NLS-2$
            Column.of("NAZIV_OBVEZNIKA", "varchar(60)"), //$NON-NLS-1$ //$NON-NLS-2$
            Column.of("SJEDISTE_OBVEZNIKA", "varchar(60)"), //$NON-NLS-1$ //$NON-NLS-2$
            Column.of("EMAIL_ADRESA", "varchar(80)"), //$NON-NLS-1$ //$NON-NLS-2$
            Column.of("ODGOVORNA_OSOBA", "varchar(60)"), //$NON-NLS-1$ //$NON-NLS-2$
            Column.of("TIPOVI_OBVEZNIKA", "varchar(50)"), //$NON-NLS-1$ //$NON-NLS-2$
            Column.of("UKUP_IZNOS_NOVA", "decimal(14,2)"), //$NON-NLS-1$ //$NON-NLS-2$
            Column.of("UKUP_IZNOS_RABLJENA", "decimal(14,2)"), //$NON-NLS-1$ //$NON-NLS-2$
            Column.of("UKUP_IZNOS_NOVA_I_RAB", "decimal(14,2)"), //$NON-NLS-1$ //$NON-NLS-2$
            Column.of("DATUM_SLANJA", "datetime"), //$NON-NLS-1$ //$NON-NLS-2$
            Column.of("DATUM_KREIRANJA", "datetime"), //$NON-NLS-1$ //$NON-NLS-2$
            Column.of("DATUM_UCITANJA", "datetime"))), //$NON-NLS-1$ //$NON-NLS-2$
            "PK_ZAGLAVLJE", FORM_KEY, null, null, null); //$NON-NLS-1$

    static final Table DETALJ = new Table("MIMV_DETALJ", concat(formKeyColumns(), List.of( //$NON-NLS-1$
            Column.key("SIFRA_VOZILA", "decimal(6,0)"), //$NON-NLS-1$ //$NON-NLS-2$
            Column.of("STATUS_VOZILA", "varchar(2)"), //$NON-NLS-1$ //$NON-NLS-2$
            Column.of("VRSTA_VOZILA", "varchar(5)"), //$NON-NLS-1$ //$NON-NLS-2$
            Column.of("MARKA_VOZILA", "varchar(5)"), //$NON-NLS-1$ //$NON-NLS-2$
            Column.of("TIP_VARIJANTA_TRG_NAZIV", "varchar(50)"), //$NON-NLS-1$ //$NON-NLS-2$
            Column.of("VIN_OZNAKA", "varchar(17)"), //$NON-NLS-1$ //$NON-NLS-2$
            Column.of("VRSTA_GORIVA", "varchar(1)"), //$NON-NLS-1$ //$NON-NLS-2$
            Column.of("DATUM_PRVE_REGISTRACIJE", "decimal(8,0)"), //$NON-NLS-1$ //$NON-NLS-2$
            Column.of("PROSJ_EMISIJA_CO2", "decimal(3,0)"), //$NON-NLS-1$ //$NON-NLS-2$
            Column.of("RAZINA_EMISIJE", "varchar(5)"), //$NON-NLS-1$ //$NON-NLS-2$
            Column.of("RADNI_OBUJAM_MOTORA", "decimal(7,0)"), //$NON-NLS-1$ //$NON-NLS-2$
            Column.of("SNAGA_MOTORA", "decimal(15,3)"), //$NON-NLS-1$ //$NON-NLS-2$
            Column.of("PRODAJNA_CIJENA", "decimal(15,2)"), //$NON-NLS-1$ //$NON-NLS-2$
            Column.of("BROJ_PRIJEDJENIH_KM", "decimal(15,3)"), //$NON-NLS-1$ //$NON-NLS-2$
            Column.of("KAMPER", "varchar(2)"), //$NON-NLS-1$ //$NON-NLS-2$
            Column.of("PLUG_IN", "decimal(3,0)"), //$NON-NLS-1$ //$NON-NLS-2$
            Column.of("VOZILO_71", "varchar(2)"), //$NON-NLS-1$ //$NON-NLS-2$
            Column.of("VOZILO_81", "varchar(2)"), //$NON-NLS-1$ //$NON-NLS-2$
            Column.of("TESTNO_VOZILO", "decimal(7,2)"), //$NON-NLS-1$ //$NON-NLS-2$
            Column.of("DEPRECIJACIJA", "decimal(7,2)"), //$NON-NLS-1$ //$NON-NLS-2$
            Column.of("POREZNI_OBVEZNIK", "varchar(80)"), //$NON-NLS-1$ //$NON-NLS-2$
            Column.of("OIB", "varchar(11)"), //$NON-NLS-1$ //$NON-NLS-2$
            Column.of("BROJ_RACUNA", "varchar(30)"), //$NON-NLS-1$ //$NON-NLS-2$
            Column.of("DATUM_IZDAVANJA_RACUNA", "decimal(8,0)"), //$NON-NLS-1$ //$NON-NLS-2$
            Column.of("OBRACUNATI_IZNOS_PP", "decimal(14,2)"))), //$NON-NLS-1$ //$NON-NLS-2$
            "PK_MIMV_DETALJ", withVehicle(), //$NON-NLS-1$
            "FK_DETALJ_ZAGLAVLJE", "MIMV_ZAGLAVLJE", FORM_KEY); //$NON-NLS-1$ //$NON-NLS-2$

    private static List<String> withVehicle() {
        List<String> key = new ArrayList<>(FORM_KEY);
        key.add("SIFRA_VOZILA"); //$NON-NLS-1$
        return List.copyOf(key);
    }

    /** ZAGLAVLJE before DETALJ: DETALJ has a foreign key to ZAGLAVLJE. */
    static final List<Table> TABLES = List.of(POSTAVKE, ZAGLAVLJE, DETALJ);

    private MimvSchema() {
    }

    /**
     * Statements that bring the database in line with {@link #TABLES}; empty when nothing is missing.
     * Reads only OBJECT_ID / COL_LENGTH.
     */
    static List<String> missingStatements(Connection con) throws SQLException {
        List<String> statements = new ArrayList<>();
        try (Statement st = con.createStatement()) {
            for (Table table : TABLES) {
                if (!exists(st, "SELECT OBJECT_ID(N'dbo." + table.name() + "', N'U')")) { //$NON-NLS-1$ //$NON-NLS-2$
                    statements.add(table.createSql());
                    continue;
                }
                for (Column column : table.columns()) {
                    if (exists(st, "SELECT COL_LENGTH(N'dbo." + table.name() + "', N'" + column.name() + "')")) { //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
                        continue;
                    }
                    if (column.notNull() && column.defaultValue() == null) {
                        // A key column cannot be added to a table that already has rows; leave it to an admin.
                        log.warn("{} has no column {} and it cannot be added automatically (NOT NULL)", //$NON-NLS-1$
                                table.name(), column.name());
                        continue;
                    }
                    statements.add("ALTER TABLE dbo." + table.name() + " ADD " + column.definition()); //$NON-NLS-1$ //$NON-NLS-2$
                }
            }
        }
        return statements;
    }

    private static boolean exists(Statement st, String sql) throws SQLException {
        try (ResultSet rs = st.executeQuery(sql)) {
            return rs.next() && rs.getObject(1) != null;
        }
    }

    /**
     * Creates the missing MIMV tables / columns on this connection.
     *
     * @param user SQL login of the connection, only for the error message
     * @throws MimvSchemaException when something is missing and the database refused to create it
     */
    public static void ensure(Connection con, String database, String user) throws SQLException {
        List<String> statements;
        try {
            statements = missingStatements(con);
        } catch (SQLException e) {
            // Never block a working company because the check itself failed.
            log.warn("Could not check the MIMV tables in {}: {}", database, e.getMessage()); //$NON-NLS-1$
            return;
        }
        if (statements.isEmpty()) {
            return;
        }
        try (Statement st = con.createStatement()) {
            for (String sql : statements) {
                log.info("MIMV schema in {}: {}", database, sql.lines().findFirst().orElse(sql)); //$NON-NLS-1$
                try {
                    st.execute(sql);
                } catch (SQLException e) {
                    if (sql.startsWith("CREATE TABLE")) { //$NON-NLS-1$
                        // Without the table MIMV cannot work at all: tell the user what to run.
                        throw new MimvSchemaException(database, user, e);
                    }
                    // A missing optional column (e.g. DATUM_SLANJA) is tolerated by the repository,
                    // so a user with only SELECT/INSERT/UPDATE/DELETE on the tables keeps working.
                    log.warn("MIMV schema in {}: could not run '{}' as {}: {}", database, sql, user, e.getMessage()); //$NON-NLS-1$
                }
            }
        }
        log.info("MIMV schema in {}: {} statement(s) checked", database, statements.size()); //$NON-NLS-1$
    }
}
