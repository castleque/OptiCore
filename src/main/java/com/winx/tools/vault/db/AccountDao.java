package com.winx.tools.vault.db;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/** The one account of «Сейф»: its name, password hash and the salt of the encryption key. */
public final class AccountDao {

    /** @param keySalt Base64 */
    public record Account(String username, String passwordHash, String keySalt) {}

    private final VaultDb db;

    public AccountDao(VaultDb db) {
        this.db = db;
    }

    public boolean exists() throws SQLException {
        return find() != null;
    }

    /** Null before the first start. */
    public Account find() throws SQLException {
        try (Connection c = db.connect();
             PreparedStatement ps = c.prepareStatement("SELECT username, password_hash, key_salt FROM account WHERE id = ?")) {
            ps.setInt(1, 1);
            try (ResultSet r = ps.executeQuery()) {
                return r.next() ? new Account(r.getString(1), r.getString(2), r.getString(3)) : null;
            }
        }
    }

    public void create(Account a) throws SQLException {
        try (Connection c = db.connect();
             PreparedStatement ps = c.prepareStatement("INSERT INTO account(id, username, password_hash, key_salt, created) VALUES (?, ?, ?, ?, ?)")) {
            ps.setInt(1, 1);
            ps.setString(2, a.username());
            ps.setString(3, a.passwordHash());
            ps.setString(4, a.keySalt());
            ps.setString(5, LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME));
            ps.executeUpdate();
        }
    }

    /** Inside the transaction of a password change, so the records and the key never disagree. */
    void update(Connection c, String passwordHash, String keySalt) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("UPDATE account SET password_hash = ?, key_salt = ? WHERE id = ?")) {
            ps.setString(1, passwordHash);
            ps.setString(2, keySalt);
            ps.setInt(3, 1);
            ps.executeUpdate();
        }
    }
}
