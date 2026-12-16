package com.winx.tools.vault;

import com.winx.tools.vault.model.Kind;
import com.winx.tools.vault.model.VaultCheck;
import com.winx.tools.vault.model.VaultItem;
import com.winx.tools.vault.security.Crypto;
import com.winx.tools.vault.security.Lockout;
import com.winx.tools.vault.security.PasswordUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** «Сейф»: the account, the lockout, encryption in the file, the records, the copy. */
class VaultTest {

    @TempDir Path dir;

    /** A clock the test moves by hand. */
    static final class Hand extends Clock {
        Instant now = Instant.parse("2026-12-16T10:00:00Z");
        @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId z) { return this; }
        @Override public Instant instant() { return now; }
    }

    private static VaultItem card() {
        return new VaultItem(0, Kind.CARD, "Основная карта", "4242 4242 4242 4242", "1234", "08/29", "IVAN PETROV", "321", "зарплатная", "");
    }

    @Test
    void passwordsAreHashedWithSaltAndCheckedRight() {
        String a = PasswordUtil.hash("correct horse".toCharArray());
        String b = PasswordUtil.hash("correct horse".toCharArray());
        assertNotEquals(a, b, "each hash has its own salt");
        assertFalse(a.contains("correct"));
        assertTrue(PasswordUtil.verify("correct horse".toCharArray(), a));
        assertFalse(PasswordUtil.verify("correct horsE".toCharArray(), a));
        assertFalse(PasswordUtil.verify("x".toCharArray(), "broken"));
    }

    @Test
    void eachValueGetsItsOwnIvAndAnotherKeyCannotReadIt() {
        byte[] salt = PasswordUtil.salt();
        Crypto c = new Crypto("password1".toCharArray(), salt);
        String x = c.encrypt("4242");
        assertNotEquals(x, c.encrypt("4242"));
        assertEquals("4242", c.decrypt(x));
        Crypto other = new Crypto("password2".toCharArray(), salt);
        assertThrows(Crypto.WrongKeyException.class, () -> other.decrypt(x));
        c.forget();
        assertFalse(c.open());
        assertThrows(IllegalStateException.class, () -> c.decrypt(x));
    }

    @Test
    void fiveWrongPasswordsLockForThirtySeconds() throws Exception {
        Hand clock = new Hand();
        Vault v = new Vault(dir.resolve("vault.db"), clock);
        assertFalse(v.prepare(), "no account before the first start");
        v.create("castle", "secret-pass".toCharArray());
        assertTrue(v.isOpen());
        v.lock();
        assertFalse(v.isOpen());
        assertThrows(IllegalStateException.class, v::items);

        assertEquals(Vault.Answer.WRONG, v.unlock("someone", "secret-pass".toCharArray()), "a wrong name looks like a wrong password");
        for (int i = 0; i < Lockout.TRIES - 2; i++) assertEquals(Vault.Answer.WRONG, v.unlock("castle", "nope-nope".toCharArray()));
        assertEquals(Vault.Answer.WAIT, v.unlock("castle", "nope-nope".toCharArray()), "the fifth wrong one locks");
        assertEquals(30, v.waitSeconds());
        assertEquals(Vault.Answer.WAIT, v.unlock("castle", "secret-pass".toCharArray()), "even the right password waits");
        clock.now = clock.now.plus(Duration.ofSeconds(31));
        assertEquals(Vault.Answer.OPEN, v.unlock("castle", "secret-pass".toCharArray()));
        assertEquals("castle", v.user());
    }

    @Test
    void recordsAreUnreadableInTheFileAndFoundByTitle() throws Exception {
        Vault v = new Vault(dir.resolve("vault.db"));
        v.prepare();
        v.create("castle", "secret-pass".toCharArray());
        VaultItem saved = v.items().insert(card());
        v.items().insert(new VaultItem(0, Kind.PASSWORD, "Почта Google", "me@example.com", "hunter2!", "", "", "", "", ""));
        v.items().insert(new VaultItem(0, Kind.NOTE, "Сбербанк ответы", "", "", "", "", "", "девичья фамилия", ""));

        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + dir.resolve("vault.db"));
             Statement st = c.createStatement(); ResultSet r = st.executeQuery("SELECT title, login, cvv, note FROM item ORDER BY id")) {
            r.next();
            assertEquals("Основная карта", r.getString(1), "the title stays readable for the search");
            assertFalse(r.getString(2).contains("4242"));
            assertNotEquals("321", r.getString(3));
            assertFalse(r.getString(4).contains("зарплат"));
        }

        assertEquals(3, v.items().find("", null).size());
        assertEquals(List.of("Сбербанк ответы"), v.items().find("сбер", null).stream().map(VaultItem::title).toList(), "any case, Cyrillic too");
        assertEquals(List.of("Почта Google"), v.items().find("", Kind.PASSWORD).stream().map(VaultItem::title).toList());
        assertTrue(v.items().find("100%", null).isEmpty(), "% is a letter, not a wildcard");
        assertTrue(v.items().find("' OR 1=1 --", null).isEmpty(), "the search is a value, not SQL");

        VaultItem read = v.items().find("Основная", Kind.CARD).get(0);
        assertEquals("4242 4242 4242 4242", read.login());
        assertEquals("321", read.cvv());
        assertEquals("•••• 4242", read.shortLine());

        v.items().update(new VaultItem(saved.id(), Kind.CARD, "Основная карта", read.login(), "", "09/30", "", "", "", ""));
        assertEquals("09/30", v.items().find("Основная", null).get(0).expiry());
        assertEquals(Map.of(Kind.PASSWORD, 1, Kind.CARD, 1, Kind.NOTE, 1, Kind.OTHER, 0), v.items().countByKind());
        v.items().delete(saved.id());
        assertEquals(2, v.items().find("", null).size());
    }

    @Test
    void aNewPasswordEncryptsEverythingAgain() throws Exception {
        Vault v = new Vault(dir.resolve("vault.db"));
        v.prepare();
        v.create("castle", "secret-pass".toCharArray());
        v.items().insert(card());
        assertFalse(v.changePassword("wrong-old".toCharArray(), "new-secret".toCharArray()));
        assertTrue(v.changePassword("secret-pass".toCharArray(), "new-secret".toCharArray()));
        assertEquals("321", v.items().find("", null).get(0).cvv());
        v.lock();
        assertEquals(Vault.Answer.WRONG, v.unlock("castle", "secret-pass".toCharArray()));
        assertEquals(Vault.Answer.OPEN, v.unlock("castle", "new-secret".toCharArray()));
        assertEquals("4242 4242 4242 4242", v.items().find("", null).get(0).login());
    }

    @Test
    void aCopyBringsDeletedRecordsBack() throws Exception {
        Vault v = new Vault(dir.resolve("data").resolve("vault.db"));
        v.prepare();
        v.create("castle", "secret-pass".toCharArray());
        VaultItem c = v.items().insert(card());
        Path copy = dir.resolve("копия сейфа.db");
        v.db().backupTo(copy);
        v.items().delete(c.id());
        assertTrue(v.items().find("", null).isEmpty());

        v.restore(copy);
        assertFalse(v.isOpen(), "after a restore the password is asked again");
        assertEquals(Vault.Answer.OPEN, v.unlock("castle", "secret-pass".toCharArray()));
        assertEquals("321", v.items().find("", null).get(0).cvv());

        Path junk = dir.resolve("junk.db");
        java.nio.file.Files.writeString(junk, "not a database");
        assertThrows(java.sql.SQLException.class, () -> v.restore(junk));
    }

    @Test
    void cardsAreCheckedForTyposNotForStyle() {
        YearMonth now = YearMonth.of(2026, 12);
        assertTrue(VaultCheck.item(card(), now).ok());
        assertTrue(VaultCheck.item(new VaultItem(0, Kind.CARD, "x", "4242-4242-4242-4242", "", "8/2029", "", "", "", ""), now).ok());
        Map<String, String> e = VaultCheck.item(new VaultItem(0, Kind.CARD, "", "4242 4242 4242 4241", "12", "13/29", "", "12345", "", ""), now).errors();
        assertEquals(List.of("title", "login", "expiry", "cvv", "secret"), List.copyOf(e.keySet()));
        assertTrue(e.get("login").contains("опечатка"));
        VaultCheck.Result old = VaultCheck.item(new VaultItem(0, Kind.CARD, "x", "4242424242424242", "", "01/25", "", "", "", ""), now);
        assertTrue(old.ok(), "an expired card may still be kept");
        assertTrue(old.warnings().containsKey("expiry"));
        assertFalse(VaultCheck.item(VaultItem.empty(Kind.PASSWORD).withId(0, ""), now).ok());

        assertFalse(VaultCheck.account("ab", "short".toCharArray(), "short".toCharArray()).ok());
        assertEquals(List.of("again"), List.copyOf(VaultCheck.account("castle", "12345678".toCharArray(), "12345679".toCharArray()).errors().keySet()));
        assertTrue(VaultCheck.account("castle", "12345678".toCharArray(), "12345678".toCharArray()).ok());

        assertEquals(Kind.CARD, VaultCheck.guess("4242 4242 4242 4242"));
        assertEquals(Kind.PASSWORD, VaultCheck.guess("Qwerty2026"));
        assertEquals(Kind.NOTE, VaultCheck.guess("купить хлеб"));
        assertEquals(Kind.NOTE, VaultCheck.guess("123"));
    }

    /** FXMLLoader needs javax.script: without java.scripting the packaged program waited on «Открываю сейф…» for ever. */
    @Test
    void packagedProgramHasTheModulesOfTheVault() throws Exception {
        for (String script : List.of("packaging/build-exe.ps1", "packaging/build-linux.sh")) {
            String text = java.nio.file.Files.readString(Path.of(script));
            for (String module : List.of("java.scripting", "java.sql")) {
                assertTrue(text.matches("(?s).*modules\\W[^\\n]*\\b" + java.util.regex.Pattern.quote(module) + "\\b.*"), script + " has no " + module);
            }
        }
    }
}
