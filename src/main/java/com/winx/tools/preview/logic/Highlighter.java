package com.winx.tools.preview.logic;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Colours code by words, strings, numbers and comments. Not a compiler: it knows the words of a language
 * and how its comments and strings look, which is enough to read the code comfortably.
 */
public final class Highlighter {

    public enum Style { PLAIN, WORD, STRING, NUMBER, COMMENT, TAG }

    public record Piece(String text, Style style) {}

    /** lineComment, blockStart and blockEnd are null when the language has none. */
    public record Language(String name, Set<String> words, String lineComment, String blockStart, String blockEnd,
                           String quotes, boolean markup, boolean anyCase) {}

    private static final Map<String, Language> BY_EXTENSION = new HashMap<>();
    private static final Set<String> ANY_CASE = Set.of("SQL", "Batch", "PowerShell", "Pascal", "Visual Basic");

    private static void add(String name, String extensions, String words, String line, String start, String end, String quotes) {
        Language l = new Language(name, Set.of(words.split(" ")), line, start, end, quotes,
                name.equals("HTML") || name.equals("XML"), ANY_CASE.contains(name));
        for (String e : extensions.split(" ")) BY_EXTENSION.put(e, l);
    }

    private static final String C_LIKE = "break case class const continue default do else enum false for if null private protected public return static switch this throw true try while ";

    static {
        add("Java", "java", C_LIKE + "abstract assert boolean byte catch char double extends final finally float implements import instanceof int interface long native new package permits record sealed short super synchronized throws transient var void volatile yield", "//", "/*", "*/", "\"'");
        add("Kotlin", "kt kts", C_LIKE + "abstract as by catch companion constructor data finally fun import in init inline interface internal is lateinit object open operator override package super suspend typealias val var vararg when where", "//", "/*", "*/", "\"'");
        add("JavaScript", "js mjs cjs jsx ts tsx vue svelte", C_LIKE + "abstract any as async await boolean catch debugger delete export extends finally from function get implements import in instanceof interface keyof let namespace new number of readonly set string super type typeof undefined var void with yield", "//", "/*", "*/", "\"'`");
        add("Python", "py pyw pyi", "False None True and as assert async await break case class continue def del elif else except finally for from global if import in is lambda match nonlocal not or pass raise return self try while with yield", "#", null, null, "\"'");
        add("C / C++", "c h cpp hpp cc hh cxx ino", C_LIKE + "auto bool catch char constexpr delete double explicit extern float friend goto inline int long mutable namespace new noexcept nullptr operator register short signed sizeof struct template typedef typename union unsigned using virtual void volatile", "//", "/*", "*/", "\"'");
        add("C#", "cs", C_LIKE + "abstract as async await base bool byte catch char decimal delegate double event explicit finally float foreach get implicit in int interface internal is lock long namespace new object operator out override params readonly record ref sealed set short string struct typeof uint ulong using var virtual void volatile", "//", "/*", "*/", "\"'");
        add("Go", "go", "break case chan const continue default defer else fallthrough false for func go goto if import interface map nil package range return select struct switch true type var", "//", "/*", "*/", "\"'`");
        add("Rust", "rs", "as async await break const continue crate dyn else enum extern false fn for if impl in let loop match mod move mut pub ref return self Self static struct super trait true type unsafe use where while", "//", "/*", "*/", "\"");
        add("PHP", "php", C_LIKE + "abstract and array as catch declare echo elseif extends final finally fn foreach function global implements include instanceof interface namespace new or require use var", "//", "/*", "*/", "\"'");
        add("Swift", "swift", "as break case catch class continue default defer do else enum extension false fileprivate for func guard if import in init inout internal is let nil open override private protocol public return self static struct super switch throw throws true try var where while", "//", "/*", "*/", "\"");
        add("Dart", "dart", C_LIKE + "abstract as async await catch extends final finally implements import in is late new required super var void with yield", "//", "/*", "*/", "\"'");
        add("Ruby", "rb", "alias and begin break case class def do else elsif end ensure false for if in module next nil not or redo rescue retry return self super then true undef unless until when while yield", "#", null, null, "\"'");
        add("Lua", "lua", "and break do else elseif end false for function goto if in local nil not or repeat return then true until while", "--", "--[[", "]]", "\"'");
        add("Pascal", "pas dpr pp", "and array as begin case class const constructor destructor div do downto else end except finally for function if implementation in inherited interface is mod nil not object of or private procedure program property protected public record repeat set string then to try type unit until uses var while with", "//", "{", "}", "'");
        add("Visual Basic", "vb vbs bas", "and as boolean byref byval call case class const dim do each else elseif end exit false for function get if in integer is let loop me module new next not nothing on option or private property public redim return select set string sub then to true until wend while with", "'", null, null, "\"");
        add("SQL", "sql", "add all alter and as asc begin between by case column commit constraint create cross database default delete desc distinct drop else end exists foreign from full function group having if in index inner insert into is join key left like limit not null on or order outer primary procedure references right rollback select set table then top transaction trigger union unique update values view when where with", "--", "/*", "*/", "'\"");
        add("PowerShell", "ps1 psm1 psd1", "begin break catch class continue data do else elseif end enum exit filter finally for foreach from function if in param process return switch throw trap try until using while", "#", "<#", "#>", "\"'");
        add("Shell", "sh bash zsh", "break case continue do done echo elif else esac exit export fi for function if in local read return select set shift source then trap until unset while", "#", null, null, "\"'");
        add("Batch", "bat cmd", "call cd cls copy del do echo else endlocal exist exit for goto if in mkdir move not off on pause rd ren set setlocal shift start title", "rem ", null, null, "\"");
        add("CSS", "css scss less", "important from to media import keyframes supports include mixin extend", null, "/*", "*/", "\"'");
        add("JSON", "json jsonc webmanifest", "true false null", "//", "/*", "*/", "\"");
        add("YAML", "yml yaml toml", "true false null yes no on off", "#", null, null, "\"'");
        add("XML", "xml fxml xaml plist csproj xsd xsl config", "-", null, "<!--", "-->", "\"'");
        add("HTML", "html htm xhtml", "-", null, "<!--", "-->", "\"'");
        add("Gradle", "gradle groovy", "def if else for while return new import class true false null apply plugins dependencies repositories task", "//", "/*", "*/", "\"'");
        add("Docker", "dockerfile", "FROM RUN CMD LABEL EXPOSE ENV ADD COPY ENTRYPOINT VOLUME USER WORKDIR ARG", "#", null, null, "\"'");
        add("Makefile", "makefile mk cmake", "if else endif ifeq ifneq include define endef export function endfunction foreach set", "#", null, null, "\"'");
    }

    private Highlighter() {}

    /** null when it is not code. Files without an extension, such as Dockerfile, go by their name. */
    public static Language language(String extension) {
        return BY_EXTENSION.get(extension);
    }

    /** One list of pieces per line; a comment may continue over lines. */
    public static List<List<Piece>> highlight(List<String> lines, Language l) {
        List<List<Piece>> out = new ArrayList<>(lines.size());
        boolean[] state = new boolean[2]; // inside a block comment, inside a tag
        for (String line : lines) out.add(l == null ? List.of(new Piece(line, Style.PLAIN)) : line(line, l, state));
        return out;
    }

    /** Splits one line into coloured pieces. A comment or a text that goes on to the next line is kept in state. */
    private static List<Piece> line(String s, Language l, boolean[] state) {
        List<Piece> out = new ArrayList<>();
        int i = 0;
        int plain = 0;
        while (i < s.length()) {
            int end = i;
            Style style = Style.PLAIN;
            char c = s.charAt(i);
            if (state[0] || l.blockStart() != null && s.startsWith(l.blockStart(), i)) {
                int close = s.indexOf(l.blockEnd(), state[0] ? i : i + l.blockStart().length());
                state[0] = close < 0;
                end = close < 0 ? s.length() : close + l.blockEnd().length();
                style = Style.COMMENT;
            } else if (l.lineComment() != null && s.regionMatches(l.anyCase(), i, l.lineComment(), 0, l.lineComment().length())) {
                end = s.length();
                style = Style.COMMENT;
            } else if (l.markup() && (c == '<' || state[1] && (c == '>' || c == '/'))) {
                state[1] = c != '>';
                end = i + 1;
                while (c == '<' && end < s.length() && (Character.isLetterOrDigit(s.charAt(end)) || "/!?-:_".indexOf(s.charAt(end)) >= 0)) end++;
                style = Style.TAG;
            } else if (l.quotes().indexOf(c) >= 0 && (!l.markup() || state[1])) {
                end = i + 1;
                while (end < s.length() && s.charAt(end) != c) end += s.charAt(end) == '\\' ? 2 : 1;
                end = Math.min(s.length(), end + 1);
                style = Style.STRING;
            } else if (!l.markup() && Character.isDigit(c)) {
                while (end < s.length() && (Character.isLetterOrDigit(s.charAt(end)) || s.charAt(end) == '.')) end++;
                style = Style.NUMBER;
            } else if (Character.isJavaIdentifierStart(c)) {
                while (end < s.length() && Character.isJavaIdentifierPart(s.charAt(end))) end++;
                String w = s.substring(i, end);
                if (l.markup() ? state[1] : l.words().contains(l.anyCase() ? w.toLowerCase(Locale.ROOT) : w)) {
                    style = Style.WORD;
                } else {
                    i = end;
                    continue;
                }
            } else {
                i++;
                continue;
            }
            if (plain < i) out.add(new Piece(s.substring(plain, i), Style.PLAIN));
            out.add(new Piece(s.substring(i, end), style));
            i = end;
            plain = end;
        }
        if (plain < s.length() || out.isEmpty()) out.add(new Piece(s.substring(plain), Style.PLAIN));
        return out;
    }
}
