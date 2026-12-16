package com.winx.tools.vault;

import com.winx.tools.vault.db.AccountDao;
import com.winx.tools.vault.db.ItemDao;
import com.winx.tools.vault.db.VaultDb;
import com.winx.tools.vault.security.Crypto;
import com.winx.tools.vault.security.Lockout;
import com.winx.tools.vault.security.PasswordUtil;

import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Clock;
import java.util.Arrays;
import java.util.Base64;

/**
 * «Сейф» as a whole: its file, whether it is open, the key while it is. Every method may take a
 * second or so (PBKDF2), so the screens call them off the window thread.
 */
public final class Vault {

    public enum Answer { OPEN, WRONG, WAIT }

    private final VaultDb db;
    private final AccountDao accounts;
    private final Lockout lockout;
    private volatile Crypto crypto;
    private volatile ItemDao items;
    private volatile String user;

    public Vault(Path file) {
        this(file, Clock.systemUTC());
    }

    Vault(Path file, Clock clock) {
        this.db = new VaultDb(file);
        this.accounts = new AccountDao(db);
        this.lockout = new Lockout(clock);
    }

    public VaultDb db() {
        return db;
    }

    /** Makes the tables; true when an account already exists. */
    public boolean prepare() throws SQLException {
        db.create();
        return accounts.exists();
    }

    /** First start: the account, and «Сейф» is open right after. The password is wiped from the array. */
    public void create(String username, char[] password) throws SQLException {
        try {
            byte[] keySalt = PasswordUtil.salt();
            accounts.create(new AccountDao.Account(username.strip(), PasswordUtil.hash(password), Base64.getEncoder().encodeToString(keySalt)));
            open(username.strip(), new Crypto(password, keySalt));
        } finally {
            Arrays.fill(password, '\0');
        }
    }

    /**
     * One answer for a wrong name and a wrong password, so neither can be guessed apart.
     * After {@link Lockout#TRIES} wrong ones in a row nothing is checked for a while.
     */
    public Answer unlock(String username, char[] password) throws SQLException {
        try {
            if (lockout.waitSeconds() > 0) return Answer.WAIT;
            AccountDao.Account a = accounts.find();
            boolean right = a != null && PasswordUtil.verify(password, a.passwordHash()) && a.username().equals(username.strip());
            if (!right) {
                lockout.failed();
                return lockout.waitSeconds() > 0 ? Answer.WAIT : Answer.WRONG;
            }
            lockout.succeeded();
            open(a.username(), new Crypto(password, Base64.getDecoder().decode(a.keySalt())));
            return Answer.OPEN;
        } finally {
            Arrays.fill(password, '\0');
        }
    }

    public long waitSeconds() {
        return lockout.waitSeconds();
    }

    /** The name of the account, to fill in the login screen; null before the first start. */
    public String username() throws SQLException {
        AccountDao.Account a = accounts.find();
        return a == null ? null : a.username();
    }

    private void open(String name, Crypto c) {
        crypto = c;
        items = new ItemDao(db, c);
        user = name;
    }

    /** Wipes the key from memory; the records cannot be read until the password is typed again. */
    public void lock() {
        Crypto c = crypto;
        crypto = null;
        items = null;
        user = null;
        if (c != null) c.forget();
    }

    public boolean isOpen() {
        Crypto c = crypto;
        return c != null && c.open();
    }

    /** The records, while open. */
    public ItemDao items() {
        ItemDao i = items;
        if (i == null) throw new IllegalStateException("«Сейф» is locked");
        return i;
    }

    public String user() {
        return user;
    }

    /** @return false when the old password is wrong; nothing changes then */
    public boolean changePassword(char[] old, char[] fresh) throws SQLException {
        try {
            AccountDao.Account a = accounts.find();
            if (a == null || !isOpen() || !PasswordUtil.verify(old, a.passwordHash())) return false;
            byte[] keySalt = PasswordUtil.salt();
            Crypto next = new Crypto(fresh, keySalt);
            ItemDao.reencrypt(db, crypto, next, PasswordUtil.hash(fresh), keySalt);
            Crypto was = crypto;
            open(a.username(), next);
            was.forget();
            return true;
        } finally {
            Arrays.fill(old, '\0');
            Arrays.fill(fresh, '\0');
        }
    }

    /** Puts a copy back and locks: the copy may have another password. */
    public void restore(Path from) throws SQLException {
        lock();
        db.restoreFrom(from);
        db.create();
    }
}
