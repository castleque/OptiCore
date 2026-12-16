package com.winx.tools.vault.model;

/**
 * One record of «Сейф», with its values already decrypted. Which fields mean what depends on the kind:
 * for a card {@code login} is the number and {@code secret} the PIN, for a password the login and the password.
 *
 * @param id      0 for a record not saved yet
 * @param expiry  of a card, "MM/YY"; empty for the other kinds
 * @param updated when it was last changed, "yyyy-MM-dd HH:mm"
 */
public record VaultItem(long id, Kind kind, String title, String login, String secret, String expiry, String holder,
                        String cvv, String note, String updated) {

    public static VaultItem empty(Kind kind) {
        return new VaultItem(0, kind, "", "", "", "", "", "", "", "");
    }

    public VaultItem withId(long newId, String when) {
        return new VaultItem(newId, kind, title, login, secret, expiry, holder, cvv, note, when);
    }

    /** "•••• 4242" for a card, the login otherwise: what the table may show. */
    public String shortLine() {
        if (kind == Kind.CARD) {
            String digits = login.replaceAll("\\D", "");
            return digits.length() >= 4 ? "•••• " + digits.substring(digits.length() - 4) : "";
        }
        return login;
    }
}
