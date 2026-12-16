package com.winx.tools.vault.db;

import com.winx.tools.vault.model.Kind;
import com.winx.tools.vault.model.VaultItem;
import com.winx.tools.vault.security.Crypto;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The records of «Сейф». Login, secret, expiry, holder, CVV and note are encrypted here, on the way
 * in and out, so the rest of the program sees plain values and the file only Base64 noise. The title
 * stays readable: it is what the search looks in.
 */
public final class ItemDao {

    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final String SELECT = """
            SELECT i.id, c.code, i.title, i.login, i.secret, i.expiry, i.holder, i.cvv, i.note, i.updated
            FROM item i JOIN category c ON c.id = i.category_id""";

    private final VaultDb db;
    private final Crypto crypto;

    public ItemDao(VaultDb db, Crypto crypto) {
        this.db = db;
        this.crypto = crypto;
    }

    /**
     * @param search part of the title, any case; "" for all
     * @param kind   null for all kinds
     * @return newest change first
     */
    public List<VaultItem> find(String search, Kind kind) throws SQLException {
        String sql = SELECT + " WHERE lower_any(i.title) LIKE lower_any(?) ESCAPE '\\' AND (? IS NULL OR c.code = ?) ORDER BY i.updated DESC, i.id DESC";
        try (Connection c = db.connect(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, "%" + like(search.strip()) + "%");
            ps.setString(2, kind == null ? null : kind.code());
            ps.setString(3, kind == null ? null : kind.code());
            try (ResultSet r = ps.executeQuery()) {
                List<VaultItem> out = new ArrayList<>();
                while (r.next()) out.add(read(r));
                return out;
            }
        }
    }

    /** @return the record with its new id */
    public VaultItem insert(VaultItem i) throws SQLException {
        String now = now();
        String sql = "INSERT INTO item(category_id, title, login, secret, expiry, holder, cvv, note, created, updated) "
                + "VALUES ((SELECT id FROM category WHERE code = ?), ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        try (Connection c = db.connect(); PreparedStatement ps = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            fill(ps, i);
            ps.setString(9, now);
            ps.setString(10, now);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                keys.next();
                return i.withId(keys.getLong(1), now);
            }
        }
    }

    public VaultItem update(VaultItem i) throws SQLException {
        String now = now();
        String sql = "UPDATE item SET category_id = (SELECT id FROM category WHERE code = ?), title = ?, login = ?, secret = ?, "
                + "expiry = ?, holder = ?, cvv = ?, note = ?, updated = ? WHERE id = ?";
        try (Connection c = db.connect(); PreparedStatement ps = c.prepareStatement(sql)) {
            fill(ps, i);
            ps.setString(9, now);
            ps.setLong(10, i.id());
            if (ps.executeUpdate() != 1) throw new SQLException("no record " + i.id());
            return i.withId(i.id(), now);
        }
    }

    public void delete(long id) throws SQLException {
        try (Connection c = db.connect(); PreparedStatement ps = c.prepareStatement("DELETE FROM item WHERE id = ?")) {
            ps.setLong(1, id);
            ps.executeUpdate();
        }
    }

    /** The report: how many records of each kind, all four kinds even when empty. */
    public Map<Kind, Integer> countByKind() throws SQLException {
        String sql = "SELECT c.code, count(i.id) FROM category c LEFT JOIN item i ON i.category_id = c.id GROUP BY c.id ORDER BY c.sort";
        Map<Kind, Integer> out = new LinkedHashMap<>();
        try (Connection c = db.connect(); PreparedStatement ps = c.prepareStatement(sql); ResultSet r = ps.executeQuery()) {
            while (r.next()) out.put(Kind.of(r.getString(1)), r.getInt(2));
        }
        return out;
    }

    /**
     * Encrypts every record again with a new key and saves the new hash, all in one transaction: either
     * everything is under the new password or nothing changed.
     */
    public static void reencrypt(VaultDb db, Crypto from, Crypto to, String newHash, byte[] newKeySalt) throws SQLException {
        try (Connection c = db.connect()) {
            c.setAutoCommit(false);
            try {
                List<long[]> ids = new ArrayList<>();
                List<String[]> values = new ArrayList<>();
                try (PreparedStatement ps = c.prepareStatement("SELECT id, login, secret, expiry, holder, cvv, note FROM item");
                     ResultSet r = ps.executeQuery()) {
                    while (r.next()) {
                        ids.add(new long[]{r.getLong(1)});
                        String[] v = new String[6];
                        for (int k = 0; k < 6; k++) v[k] = to.encrypt(from.decrypt(r.getString(k + 2)));
                        values.add(v);
                    }
                }
                try (PreparedStatement ps = c.prepareStatement("UPDATE item SET login = ?, secret = ?, expiry = ?, holder = ?, cvv = ?, note = ? WHERE id = ?")) {
                    for (int n = 0; n < ids.size(); n++) {
                        for (int k = 0; k < 6; k++) ps.setString(k + 1, values.get(n)[k]);
                        ps.setLong(7, ids.get(n)[0]);
                        ps.addBatch();
                    }
                    ps.executeBatch();
                }
                new AccountDao(db).update(c, newHash, java.util.Base64.getEncoder().encodeToString(newKeySalt));
                c.commit();
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            }
        }
    }

    private void fill(PreparedStatement ps, VaultItem i) throws SQLException {
        ps.setString(1, i.kind().code());
        ps.setString(2, i.title().strip());
        ps.setString(3, crypto.encrypt(i.login()));
        ps.setString(4, crypto.encrypt(i.secret()));
        ps.setString(5, crypto.encrypt(i.expiry()));
        ps.setString(6, crypto.encrypt(i.holder()));
        ps.setString(7, crypto.encrypt(i.cvv()));
        ps.setString(8, crypto.encrypt(i.note()));
    }

    private VaultItem read(ResultSet r) throws SQLException {
        return new VaultItem(r.getLong(1), Kind.of(r.getString(2)), r.getString(3), plain(r.getString(4)), plain(r.getString(5)),
                plain(r.getString(6)), plain(r.getString(7)), plain(r.getString(8)), plain(r.getString(9)), r.getString(10));
    }

    private String plain(String stored) {
        String s = crypto.decrypt(stored);
        return s == null ? "" : s;
    }

    /** % and _ in the search are letters, not wildcards. */
    static String like(String s) {
        return s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static String now() {
        return LocalDateTime.now().format(WHEN);
    }
}
