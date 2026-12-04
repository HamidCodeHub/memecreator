import org.flywaydb.core.Flyway;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * One-off: copies memecreator's H2 file database into the (empty) PostgreSQL database. Run by
 * deploy/h2-to-postgres.sh with the app's own jars on the classpath (JDBC drivers, Flyway, db/migration).
 *
 * <ol>
 *   <li>Flyway creates the tables in PostgreSQL from the same migrations the app uses.</li>
 *   <li>Every row of every table is copied in one transaction, parents before children.</li>
 *   <li>The id sequences continue after the copied ids, and the row counts are compared.</li>
 * </ol>
 * Refuses to run when PostgreSQL already has accounts, so it can't copy twice.
 *
 * Usage: java -cp 'BOOT-INF/classes:BOOT-INF/lib/*' MigrateH2ToPostgres.java H2_URL PG_URL PG_USER (password in
 * the MEME_DB_PASSWORD environment variable)
 */
public class MigrateH2ToPostgres {

    /** All tables, parents first. */
    static final List<String> TABLES = List.of("user_account", "login_identity", "email_token", "meme_set",
            "favorite", "shared_meme", "user_api_key", "meme", "template_page", "example_meme", "meme_job");

    /** Tables whose "id" is an identity column. */
    static final Set<String> WITH_ID = Set.of("user_account", "login_identity", "meme_set", "favorite",
            "user_api_key", "meme", "example_meme", "meme_job");

    public static void main(String[] args) throws Exception {
        String h2Url = args[0];
        String pgUrl = args[1];
        String pgUser = args[2];
        String pgPassword = System.getenv("MEME_DB_PASSWORD");

        try (Connection h2 = DriverManager.getConnection(h2Url, "sa", "")) {
            int h2Version = flywayVersion(h2);
            System.out.println("H2: migrations up to V" + h2Version);
            Set<String> h2Tables = tables(h2, "PUBLIC");
            h2Tables.remove("flyway_schema_history");
            if (!h2Tables.equals(new TreeSet<>(TABLES))) {
                throw new IllegalStateException("Unexpected tables in H2: " + h2Tables + " (expected " + TABLES + ")");
            }

            Flyway.configure().dataSource(pgUrl, pgUser, pgPassword).locations("classpath:db/migration").load()
                    .migrate();

            try (Connection pg = DriverManager.getConnection(pgUrl, pgUser, pgPassword)) {
                int pgVersion = flywayVersion(pg);
                if (pgVersion != h2Version) {
                    throw new IllegalStateException("Schema versions differ: H2 V" + h2Version + ", PostgreSQL V"
                            + pgVersion + ". Start the old app once so H2 is up to date, or use the matching jar.");
                }
                if (count(pg, "user_account") > 0) {
                    throw new IllegalStateException("PostgreSQL already has accounts: nothing copied.");
                }
                pg.setAutoCommit(false);
                try {
                    for (String table : TABLES) {
                        int copied = copy(h2, pg, table);
                        System.out.printf("  %-14s %d rows%n", table, copied);
                    }
                    for (String table : WITH_ID) {
                        try (Statement st = pg.createStatement()) {
                            st.execute("select setval(pg_get_serial_sequence('" + table + "', 'id'), "
                                    + "coalesce((select max(id) from " + table + "), 0) + 1, false)");
                        }
                    }
                    pg.commit();
                } catch (Exception e) {
                    pg.rollback();
                    throw e;
                }
                boolean same = true;
                for (String table : TABLES) {
                    long a = count(h2, table);
                    long b = count(pg, table);
                    same &= a == b;
                    if (a != b) {
                        System.out.println("MISMATCH " + table + ": H2 " + a + ", PostgreSQL " + b);
                    }
                }
                if (!same) {
                    throw new IllegalStateException("Row counts differ");
                }
                System.out.println("MIGRATION OK: " + count(pg, "user_account") + " accounts, "
                        + count(pg, "meme") + " memes, " + count(pg, "favorite") + " favorites");
            }
        }
    }

    static int copy(Connection h2, Connection pg, String table) throws SQLException {
        try (Statement st = h2.createStatement(); ResultSet rs = st.executeQuery("select * from " + table)) {
            ResultSetMetaData md = rs.getMetaData();
            int n = md.getColumnCount();
            List<String> columns = new ArrayList<>();
            for (int i = 1; i <= n; i++) {
                columns.add(md.getColumnName(i).toLowerCase());
            }
            String sql = "insert into " + table + " (" + String.join(", ", columns) + ") overriding system value "
                    + "values (" + "?, ".repeat(n - 1) + "?)";
            if (!WITH_ID.contains(table)) {
                sql = sql.replace(" overriding system value ", " ");
            }
            int rows = 0;
            try (PreparedStatement insert = pg.prepareStatement(sql)) {
                while (rs.next()) {
                    for (int i = 1; i <= n; i++) {
                        insert.setObject(i, rs.getObject(i));
                    }
                    insert.addBatch();
                    rows++;
                }
                if (rows > 0) {
                    insert.executeBatch();
                }
            }
            return rows;
        }
    }

    static long count(Connection c, String table) throws SQLException {
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery("select count(*) from " + table)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    static int flywayVersion(Connection c) throws SQLException {
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery(
                "select max(cast(\"version\" as int)) from \"flyway_schema_history\" where \"success\" = true")) {
            rs.next();
            return rs.getInt(1);
        }
    }

    static Set<String> tables(Connection c, String schema) throws SQLException {
        Set<String> names = new TreeSet<>();
        try (ResultSet rs = c.getMetaData().getTables(null, schema, "%", new String[] {"TABLE"})) {
            while (rs.next()) {
                names.add(rs.getString("TABLE_NAME").toLowerCase());
            }
        }
        return names;
    }
}
