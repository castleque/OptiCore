package com.winx.tools.transfer.proto;

import java.util.Locale;

/** A name that came from the other device never leads out of the folder for received files. */
public final class SafeName {

    private static final String RESERVED = " con prn aux nul com1 com2 com3 com4 com5 com6 com7 com8 com9 lpt1 lpt2 lpt3 lpt4 lpt5 lpt6 lpt7 lpt8 lpt9 ";

    private SafeName() {}

    /** "a/../b:c.txt" → "a/b_c.txt" */
    public static String path(String path) {
        StringBuilder out = new StringBuilder();
        int parts = 0;
        for (String p : path.split("[/\\\\]")) {
            String n = name(p);
            if (n.isEmpty()) continue;
            if (++parts > 20) break;
            if (out.length() > 0) out.append('/');
            out.append(n);
        }
        return out.length() == 0 ? "file" : out.toString();
    }

    private static String name(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean hidden = c >= '‪' && c <= '‮' || c >= '⁦' && c <= '⁩'; // can show "exe.jpg" for "gpj.exe"
            if (hidden) continue;
            b.append(c < ' ' || c == 127 || "<>:\"|?*".indexOf(c) >= 0 ? '_' : c);
        }
        String n = b.toString().trim();
        while (n.endsWith(".") || n.endsWith(" ")) n = n.substring(0, n.length() - 1); // Windows drops them
        if (n.length() > 150) {
            int dot = n.lastIndexOf('.');
            String end = dot > 0 && n.length() - dot <= 20 ? n.substring(dot) : "";
            n = n.substring(0, 150 - end.length()) + end;
        }
        int dot = n.indexOf('.');
        String first = (dot < 0 ? n : n.substring(0, dot)).trim().toLowerCase(Locale.ROOT);
        return !first.isEmpty() && RESERVED.contains(" " + first + " ") ? "_" + n : n;
    }
}
