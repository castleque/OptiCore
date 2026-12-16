package com.winx.tools.vault.db;

import com.winx.tools.vault.model.Kind;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * The file of «Сейф»: one SQLite database in the data folder of OptiCore. Three tables: the account
 * (password hash and key salt), the kinds of records and the records, which point to their kind.
 */
public final class VaultDb {

    private final Path file;

    public VaultDb(Path file) {
        this.file = file;
    }

    public Path file() {
        return file;
    }

    /** A new connection that checks the links between tables. Closed by the caller. */
    Connection connect() throws SQLException {
        try {
            Files.createDirectories(file.getParent());
        } catch (IOException e) {
            throw new SQLException("no folder for " + file, e);
        }
        Connection c = DriverManager.getConnection("jdbc:sqlite:" + file);
        try (Statement st = c.createStatement()) {
            st.execute("PRAGMA foreign_keys = ON");
        }
        // lower() of SQLite knows only Latin letters; the search must find «Сбер» by «сбер» too
        org.sqlite.Function.create(c, "lower_any", new org.sqlite.Function() {
            @Override
            protected void xFunc() throws SQLException {
                String v = value_text(0);
                result(v == null ? null : v.toLowerCase(java.util.Locale.ROOT));
            }
        });
        return c;
    }

    /** Makes the tables that are not there yet and the four kinds. Safe to call at every start. */
    public void create() throws SQLException {
        try (Connection c = connect(); Statement st = c.createStatement()) {
            st.execute("""
                    CREATE TABLE IF NOT EXISTS account (
                        id            INTEGER PRIMARY KEY CHECK (id = 1),
                        username      TEXT NOT NULL,
                        password_hash TEXT NOT NULL,
                        key_salt      TEXT NOT NULL,
                        created       TEXT NOT NULL)""");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS category (
                        id    INTEGER PRIMARY KEY,
                        code  TEXT NOT NULL UNIQUE,
                        sort  INTEGER NOT NULL)""");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS item (
                        id          INTEGER PRIMARY KEY AUTOINCREMENT,
                        category_id INTEGER NOT NULL REFERENCES category(id),
                        title       TEXT NOT NULL,
                        login       TEXT,
                        secret      TEXT,
                        expiry      TEXT,
                        holder      TEXT,
                        cvv         TEXT,
                        note        TEXT,
                        created     TEXT NOT NULL,
                        updated     TEXT NOT NULL)""");
            st.execute("CREATE INDEX IF NOT EXISTS item_category ON item(category_id)");
        }
        try (Connection c = connect();
             PreparedStatement ps = c.prepareStatement("INSERT OR IGNORE INTO category(code, sort) VALUES (?, ?)")) {
            for (Kind k : Kind.values()) {
                ps.setString(1, k.code());
                ps.setInt(2, k.ordinal());
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    /** Copies the whole database to another file; the encrypted columns stay encrypted. */
    public void backupTo(Path target) throws SQLException {
        try (Connection c = connect(); Statement st = c.createStatement()) {
            st.executeUpdate("backup to " + quoted(target));
        }
    }

    /**
     * Replaces the database with a copy made by {@link #backupTo}. The copy is checked first, so a
     * wrong file leaves everything as it was.
     */
    public void restoreFrom(Path source) throws SQLException {
        if (!isVault(source)) throw new SQLException("not a copy of «Сейф»: " + source);
        try (Connection c = connect(); Statement st = c.createStatement()) {
            st.executeUpdate("restore from " + quoted(source));
        }
    }

    /** The file is a SQLite database with an account and records. */
    static boolean isVault(Path f) {
        if (!Files.isRegularFile(f)) return false;
        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + f, sqliteReadOnly());
             PreparedStatement ps = c.prepareStatement("SELECT count(*) FROM sqlite_master WHERE type = 'table' AND name IN (?, ?, ?)")) {
            ps.setString(1, "account");
            ps.setString(2, "category");
            ps.setString(3, "item");
            try (ResultSet r = ps.executeQuery()) {
                return r.next() && r.getInt(1) == 3;
            }
        } catch (SQLException e) {
            return false;
        }
    }

    private static java.util.Properties sqliteReadOnly() {
        java.util.Properties p = new java.util.Properties();
        p.setProperty("open_mode", "1"); // SQLITE_OPEN_READONLY
        return p;
    }

    /**
     * The driver reads the file name of "backup to" itself, not as a "?" value, so the name goes in
     * double quotes and a name that has one is refused.
     */
    static String quoted(Path p) throws SQLException {
        String s = p.toAbsolutePath().toString();
        if (s.contains("\"") || s.contains("\n") || s.contains("\r")) throw new SQLException("this file name cannot be used: " + s);
        return "\"" + s + "\"";
    }
}
