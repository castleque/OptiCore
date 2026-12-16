package com.winx.tools.vault.model;

import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.winx.core.L.tr;

/** What is wrong with a record or an account, in plain words, field by field. Nothing here throws. */
public final class VaultCheck {

    public static final int MIN_PASSWORD = 8;
    private static final Pattern EXPIRY = Pattern.compile("(\\d{1,2})\\s*/\\s*(\\d{2}|\\d{4})");

    /**
     * @param errors   must be fixed before saving, field → message
     * @param warnings may be saved anyway
     */
    public record Result(Map<String, String> errors, Map<String, String> warnings) {
        public boolean ok() {
            return errors.isEmpty();
        }
    }

    private VaultCheck() {}

    public static Result item(VaultItem i, YearMonth now) {
        Map<String, String> e = new LinkedHashMap<>();
        Map<String, String> w = new LinkedHashMap<>();
        if (i.title().isBlank()) e.put("title", tr("Введите название."));
        else if (i.title().length() > 100) e.put("title", tr("Название — не длиннее 100 знаков."));
        if (i.note().length() > 5000) e.put("note", tr("Заметка — не длиннее 5000 знаков."));
        if (i.login().length() > 200) e.put("login", tr("Не длиннее 200 знаков."));
        if (i.secret().length() > 500) e.put("secret", tr("Не длиннее 500 знаков."));
        switch (i.kind()) {
            case PASSWORD -> {
                if (i.secret().isEmpty()) e.put("secret", tr("Введите пароль."));
            }
            case CARD -> card(i, now, e, w);
            case NOTE -> {
                if (i.note().isBlank()) e.put("note", tr("Напишите заметку."));
            }
            case OTHER -> { }
        }
        return new Result(e, w);
    }

    private static void card(VaultItem i, YearMonth now, Map<String, String> e, Map<String, String> w) {
        String number = digits(i.login());
        if (number.isEmpty()) e.put("login", tr("Введите номер карты."));
        else if (!i.login().matches("[\\d\\s-]+")) e.put("login", tr("В номере карты — только цифры, пробелы и дефисы."));
        else if (number.length() < 12 || number.length() > 19) e.put("login", tr("В номере карты от 12 до 19 цифр, сейчас {0}.", number.length()));
        else if (!luhn(number)) e.put("login", tr("Похоже, в номере опечатка — проверьте цифры."));
        if (i.expiry().isBlank()) {
            e.put("expiry", tr("Введите срок действия, например 08/29."));
        } else {
            YearMonth until = expiry(i.expiry());
            if (until == null) e.put("expiry", tr("Срок — месяц и год: ММ/ГГ, например 08/29."));
            else if (until.isBefore(now)) w.put("expiry", tr("Срок действия карты уже прошёл."));
        }
        if (!i.cvv().isEmpty() && !i.cvv().matches("\\d{3,4}")) e.put("cvv", tr("CVV — 3 или 4 цифры."));
        if (!i.secret().isEmpty() && !i.secret().matches("\\d{4,6}")) e.put("secret", tr("PIN — от 4 до 6 цифр."));
        if (i.holder().length() > 60) e.put("holder", tr("Имя владельца — не длиннее 60 знаков."));
    }

    /** "8/29", "08/2029", "08 / 29" → 2029-08; null when it is not a month and a year. */
    public static YearMonth expiry(String text) {
        Matcher m = EXPIRY.matcher(text.strip());
        if (!m.matches()) return null;
        int month = Integer.parseInt(m.group(1));
        int year = Integer.parseInt(m.group(2));
        if (month < 1 || month > 12) return null;
        return YearMonth.of(year < 100 ? 2000 + year : year, month);
    }

    /** The check digit of card numbers: catches one wrong digit and most swaps of two neighbours. */
    public static boolean luhn(String digits) {
        int sum = 0;
        boolean twice = false;
        for (int i = digits.length() - 1; i >= 0; i--) {
            int d = digits.charAt(i) - '0';
            if (d < 0 || d > 9) return false;
            if (twice && (d *= 2) > 9) d -= 9;
            sum += d;
            twice = !twice;
        }
        return !digits.isEmpty() && sum % 10 == 0;
    }

    public static String digits(String s) {
        return s.replaceAll("\\D", "");
    }

    /** The account made on the first start. */
    public static Result account(String name, char[] password, char[] again) {
        Map<String, String> e = new LinkedHashMap<>();
        String n = name.strip();
        if (n.isEmpty()) e.put("name", tr("Введите имя."));
        else if (n.length() < 3 || n.length() > 32) e.put("name", tr("Имя — от 3 до 32 знаков."));
        password(password, again, e);
        return new Result(e, Map.of());
    }

    /** A new password: long enough and typed the same twice. */
    public static void password(char[] password, char[] again, Map<String, String> e) {
        if (password.length < MIN_PASSWORD) e.put("password", tr("Пароль — не короче {0} знаков.", MIN_PASSWORD));
        else if (!java.util.Arrays.equals(password, again)) e.put("again", tr("Пароли не совпадают."));
    }

    /** What a copied text most likely is, to open the right form for it. */
    public static Kind guess(String text) {
        String t = text.strip();
        String d = digits(t);
        if (t.matches("[\\d\\s-]+") && d.length() >= 12 && d.length() <= 19 && luhn(d)) return Kind.CARD;
        if (!t.contains(" ") && !t.contains("\n") && t.length() >= 6 && t.length() <= 64
                && t.matches(".*\\d.*") && t.matches(".*\\p{L}.*")) return Kind.PASSWORD;
        return Kind.NOTE;
    }
}
