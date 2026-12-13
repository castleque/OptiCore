package com.winx.tools.preview.logic;

import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.SAXException;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Text, tables and pictures of Word, Excel and PowerPoint files, read straight from the file: no Office
 * needed. The look of the pages is simplified.
 */
public final class OfficeReader {

    public record Run(String text, boolean bold, boolean italic) {}

    public sealed interface Block {}

    /** @param heading 0 = text, 1–3 = heading levels */
    public record Paragraph(List<Run> runs, int heading, boolean bullet) implements Block {
        public String text() {
            StringBuilder b = new StringBuilder();
            runs.forEach(r -> b.append(r.text()));
            return b.toString();
        }
    }

    public record Table(List<List<String>> rows) implements Block {}

    public record Picture(byte[] data) implements Block {}

    /** A slide of a presentation starts here. */
    public record Slide(int number) implements Block {}

    /** @param cut there is more than what was read */
    public record Document(List<Block> blocks, boolean cut) {}

    public record Sheet(String name, List<List<String>> rows, int columns, boolean cut) {}

    static final int MAX_BLOCKS = 3000;
    static final int MAX_ROWS = 2000;
    static final int MAX_COLUMNS = 100;
    private static final int MAX_PICTURE = 20 * 1024 * 1024;
    private static final int MAX_PICTURES = 40;
    private static final String REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";

    private OfficeReader() {}

    // ------------------------------------------------------------------ Word

    public static Document word(Path p) throws IOException {
        try (ZipFile zip = new ZipFile(p.toFile())) {
            Reader r = new Reader(zip, "word/document.xml");
            Element body = child(parse(zip, "word/document.xml"), "body");
            if (body == null) throw new IOException("no text");
            r.blocks(body);
            return new Document(r.out, r.cut);
        }
    }

    private static final class Reader {
        final ZipFile zip;
        final Map<String, String> links;
        final List<Block> out = new ArrayList<>();
        boolean cut;
        int pictures;

        Reader(ZipFile zip, String part) throws IOException {
            this.zip = zip;
            this.links = links(zip, part);
        }

        void blocks(Element parent) throws IOException {
            for (Element e : children(parent)) {
                if (out.size() >= MAX_BLOCKS) {
                    cut = true;
                    return;
                }
                switch (e.getLocalName()) {
                    case "p" -> paragraph(e);
                    case "tbl" -> out.add(table(e));
                    case "sdt" -> {
                        if (child(e, "sdtContent") != null) blocks(child(e, "sdtContent"));
                    }
                    default -> { }
                }
            }
        }

        private void paragraph(Element p) throws IOException {
            List<Run> runs = new ArrayList<>();
            List<Block> pics = new ArrayList<>();
            walk(p, runs, pics);
            Element pr = child(p, "pPr");
            String style = attr(child(pr, "pStyle"), "val").toLowerCase(Locale.ROOT);
            int heading = style.matches("title|1|heading1") ? 1 : style.matches("2|heading2") ? 2
                    : style.matches("heading[3-9]|[3-6]") ? 3 : 0;
            out.add(new Paragraph(runs, heading, heading == 0 && child(pr, "numPr") != null));
            out.addAll(pics);
        }

        /** Word paragraphs and slide paragraphs call these things alike. */
        void walk(Element parent, List<Run> runs, List<Block> pics) throws IOException {
            for (Element e : children(parent)) {
                switch (e.getLocalName()) {
                    case "r" -> {
                        Element pr = child(e, "rPr");
                        boolean bold = on(pr, "b");
                        boolean italic = on(pr, "i");
                        for (Element x : children(e)) {
                            switch (x.getLocalName()) {
                                case "t" -> runs.add(new Run(x.getTextContent(), bold, italic));
                                case "tab" -> runs.add(new Run("    ", bold, italic));
                                case "br", "cr" -> runs.add(new Run("\n", bold, italic));
                                case "drawing", "pict", "object" -> pictures(x, pics);
                                case "AlternateContent" -> {
                                    if (child(x, "Choice") != null) pictures(child(x, "Choice"), pics);
                                }
                                default -> { }
                            }
                        }
                    }
                    case "br" -> runs.add(new Run("\n", false, false));
                    case "hyperlink", "ins", "smartTag", "sdt", "sdtContent", "fld", "fldSimple" -> walk(e, runs, pics);
                    default -> { }
                }
            }
        }

        private static boolean on(Element pr, String name) {
            if (pr == null) return false;
            if (pr.hasAttribute(name)) return pr.getAttribute(name).matches("1|true"); // slides
            Element e = child(pr, name);
            return e != null && !attr(e, "val").matches("0|false");
        }

        void pictures(Element e, List<Block> pics) throws IOException {
            for (String tag : new String[]{"blip", "imagedata"}) {
                var found = e.getElementsByTagNameNS("*", tag);
                for (int i = 0; i < found.getLength() && pictures < MAX_PICTURES; i++) {
                    byte[] d = bytes(zip, links.get(attr((Element) found.item(i), tag.equals("blip") ? "embed" : "id")));
                    if (d == null) continue;
                    pics.add(new Picture(d));
                    pictures++;
                }
            }
        }
    }

    /** A table of Word or PowerPoint: the text of each cell, paragraphs on their own lines. */
    private static Table table(Element t) {
        List<List<String>> rows = new ArrayList<>();
        for (Element tr : children(t)) {
            if (!tr.getLocalName().equals("tr") || rows.size() >= MAX_ROWS) continue;
            List<String> row = new ArrayList<>();
            for (Element tc : children(tr)) {
                if (!tc.getLocalName().equals("tc")) continue;
                StringBuilder b = new StringBuilder();
                var ps = tc.getElementsByTagNameNS("*", "p");
                for (int i = 0; i < ps.getLength(); i++) {
                    var ts = ((Element) ps.item(i)).getElementsByTagNameNS("*", "t");
                    if (i > 0) b.append('\n');
                    for (int k = 0; k < ts.getLength(); k++) b.append(ts.item(k).getTextContent());
                }
                row.add(b.toString());
            }
            rows.add(row);
        }
        return new Table(rows);
    }

    // ------------------------------------------------------------------ PowerPoint

    public static Document slides(Path p) throws IOException {
        try (ZipFile zip = new ZipFile(p.toFile())) {
            Map<String, String> links = links(zip, "ppt/presentation.xml");
            List<Block> out = new ArrayList<>();
            int n = 0;
            int pictures = 0;
            for (Element id : children(child(parse(zip, "ppt/presentation.xml"), "sldIdLst"))) {
                if (out.size() >= MAX_BLOCKS) return new Document(out, true);
                String part = links.get(id.getAttributeNS(REL, "id"));
                if (part == null || zip.getEntry(part) == null) continue;
                out.add(new Slide(++n));
                Reader r = new Reader(zip, part);
                r.pictures = pictures;
                shapes(parse(zip, part), r);
                pictures = r.pictures;
                out.addAll(r.out);
            }
            return new Document(out, false);
        }
    }

    /** Takes the text and the pictures of a slide. Dates, footers and slide numbers are left out. */
    private static void shapes(Element parent, Reader r) throws IOException {
        for (Element e : children(parent)) {
            switch (e.getLocalName()) {
                case "sp" -> {
                    var ph = e.getElementsByTagNameNS("*", "ph");
                    String type = ph.getLength() == 0 ? "" : ((Element) ph.item(0)).getAttribute("type");
                    if (type.matches("dt|ftr|sldNum")) continue;
                    boolean title = type.equals("title") || type.equals("ctrTitle");
                    for (Element p : children(child(e, "txBody"))) {
                        if (!p.getLocalName().equals("p")) continue;
                        List<Run> runs = new ArrayList<>();
                        r.walk(p, runs, r.out);
                        if (!runs.isEmpty()) r.out.add(new Paragraph(runs, title ? 1 : 0, !title && type.isEmpty() && ph.getLength() > 0));
                    }
                }
                case "pic" -> r.pictures(e, r.out);
                case "graphicFrame" -> {
                    var t = e.getElementsByTagNameNS("*", "tbl");
                    if (t.getLength() > 0) r.out.add(table((Element) t.item(0)));
                }
                case "cSld", "spTree", "grpSp" -> shapes(e, r);
                default -> { }
            }
        }
    }

    // ------------------------------------------------------------------ Excel

    public static List<Sheet> excel(Path p) throws IOException {
        try (ZipFile zip = new ZipFile(p.toFile())) {
            List<String> strings = sharedStrings(zip);
            boolean[] dates = dateStyles(zip);
            Map<String, String> links = links(zip, "xl/workbook.xml");
            Element book = parse(zip, "xl/workbook.xml");
            boolean from1904 = attr(child(book, "workbookPr"), "date1904").matches("1|true");
            List<Sheet> out = new ArrayList<>();
            for (Element s : children(child(book, "sheets"))) {
                if (s.getAttribute("state").toLowerCase(Locale.ROOT).contains("hidden")) continue;
                String part = links.get(s.getAttributeNS(REL, "id"));
                if (part == null || zip.getEntry(part) == null || !part.contains("worksheets")) continue;
                out.add(sheet(zip, part, s.getAttribute("name"), strings, dates, from1904));
                if (out.size() >= 30) break;
            }
            return out;
        } catch (XMLStreamException | NumberFormatException | IndexOutOfBoundsException e) {
            throw new IOException(e);
        }
    }

    /** Reads one sheet as a stream, so a huge workbook does not fill the memory. Stops at the limit of rows. */
    private static Sheet sheet(ZipFile zip, String part, String name, List<String> strings, boolean[] dates, boolean from1904)
            throws IOException, XMLStreamException {
        TreeMap<Integer, TreeMap<Integer, String>> cells = new TreeMap<>();
        int columns = 0;
        boolean cut = false;
        try (InputStream in = zip.getInputStream(zip.getEntry(part))) {
            XMLStreamReader x = stream(in);
            int row = -1;
            int col = -1;
            String type = null;
            int style = 0;
            StringBuilder value = new StringBuilder();
            boolean reading = false;
            while (x.hasNext() && row < MAX_ROWS) {
                int ev = x.next();
                if (ev == XMLStreamConstants.START_ELEMENT) {
                    switch (x.getLocalName()) {
                        case "row" -> {
                            String r = x.getAttributeValue(null, "r");
                            row = r == null ? row + 1 : Integer.parseInt(r) - 1;
                            col = -1;
                            if (row >= MAX_ROWS) cut = true;
                        }
                        case "c" -> {
                            String r = x.getAttributeValue(null, "r");
                            col = r == null ? col + 1 : column(r);
                            type = x.getAttributeValue(null, "t");
                            String st = x.getAttributeValue(null, "s");
                            style = st == null ? 0 : Integer.parseInt(st);
                            value.setLength(0);
                        }
                        case "v", "t" -> reading = true;
                        default -> { }
                    }
                } else if (ev == XMLStreamConstants.CHARACTERS || ev == XMLStreamConstants.CDATA) {
                    if (reading) value.append(x.getText());
                } else if (ev == XMLStreamConstants.END_ELEMENT) {
                    String tag = x.getLocalName();
                    if (tag.equals("v") || tag.equals("t")) reading = false;
                    if (!tag.equals("c") || value.isEmpty()) continue;
                    if (col >= MAX_COLUMNS) {
                        cut = true;
                        continue;
                    }
                    String v = value.toString();
                    if ("s".equals(type)) v = strings.get(Integer.parseInt(v.trim()));
                    else if ("b".equals(type)) v = v.equals("1") ? "TRUE" : "FALSE";
                    else if (type == null || type.equals("n")) v = number(v, style < dates.length && dates[style], from1904);
                    cells.computeIfAbsent(row, k -> new TreeMap<>()).put(col, v);
                    columns = Math.max(columns, col + 1);
                }
            }
        }
        List<List<String>> rows = new ArrayList<>();
        int last = cells.isEmpty() ? -1 : cells.lastKey();
        for (int r = 0; r <= last; r++) {
            Map<Integer, String> line = cells.getOrDefault(r, new TreeMap<>());
            List<String> l = new ArrayList<>(columns);
            for (int c = 0; c < columns; c++) l.add(line.getOrDefault(c, ""));
            rows.add(l);
        }
        return new Sheet(name, rows, columns, cut);
    }

    /** "BC12" → 54. */
    static int column(String ref) {
        int c = 0;
        for (int i = 0; i < ref.length() && Character.isLetter(ref.charAt(i)); i++) c = c * 26 + Character.toUpperCase(ref.charAt(i)) - 'A' + 1;
        return c - 1;
    }

    static String number(String v, boolean date, boolean from1904) {
        double d;
        try {
            d = Double.parseDouble(v);
        } catch (NumberFormatException e) {
            return v;
        }
        if (date && d >= 0 && d < 2958466) {
            java.time.LocalDateTime t = (from1904 ? java.time.LocalDate.of(1904, 1, 1) : java.time.LocalDate.of(1899, 12, 30)).atStartOfDay()
                    .plusSeconds(Math.round(d * 86400));
            String time = java.time.format.DateTimeFormatter.ofPattern("HH:mm").format(t);
            String day = java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy").format(t);
            return d < 1 ? time : d == Math.floor(d) ? day : day + " " + time;
        }
        if (Double.isNaN(d) || Double.isInfinite(d)) return v;
        // 0.30000000000000004 is how a computer keeps 0.3
        return new java.math.BigDecimal(d).round(new java.math.MathContext(12)).stripTrailingZeros().toPlainString();
    }

    /** Excel keeps repeated texts in one common list, and cells point into it. Hints of pronunciation are skipped. */
    private static List<String> sharedStrings(ZipFile zip) throws IOException, XMLStreamException {
        List<String> out = new ArrayList<>();
        ZipEntry e = zip.getEntry("xl/sharedStrings.xml");
        if (e == null) return out;
        try (InputStream in = zip.getInputStream(e)) {
            XMLStreamReader x = stream(in);
            StringBuilder b = new StringBuilder();
            boolean text = false;
            boolean phonetic = false;
            while (x.hasNext()) {
                int ev = x.next();
                if (ev == XMLStreamConstants.START_ELEMENT) {
                    if (x.getLocalName().equals("si")) b.setLength(0);
                    if (x.getLocalName().equals("rPh")) phonetic = true;
                    text = x.getLocalName().equals("t");
                } else if (ev == XMLStreamConstants.END_ELEMENT) {
                    if (x.getLocalName().equals("si")) out.add(b.toString());
                    if (x.getLocalName().equals("rPh")) phonetic = false;
                    text = false;
                } else if (text && !phonetic && (ev == XMLStreamConstants.CHARACTERS || ev == XMLStreamConstants.CDATA)) {
                    b.append(x.getText());
                }
            }
        }
        return out;
    }

    /** Which cell styles show a number as a date. */
    private static boolean[] dateStyles(ZipFile zip) throws IOException {
        if (zip.getEntry("xl/styles.xml") == null) return new boolean[0];
        Element root = parse(zip, "xl/styles.xml");
        Map<String, Boolean> own = new HashMap<>();
        for (Element f : children(child(root, "numFmts"))) {
            String code = f.getAttribute("formatCode").replaceAll("\\[[^]]*]|\"[^\"]*\"|\\\\.", "").toLowerCase(Locale.ROOT);
            own.put(f.getAttribute("numFmtId"), code.matches(".*[dyhs].*") && !code.contains("general"));
        }
        List<Element> xfs = children(child(root, "cellXfs"));
        boolean[] out = new boolean[xfs.size()];
        for (int i = 0; i < out.length; i++) {
            String id = xfs.get(i).getAttribute("numFmtId");
            out[i] = own.containsKey(id) ? own.get(id) : id.matches("1[4-9]|2[0-2]|4[5-7]");
        }
        return out;
    }

    // ------------------------------------------------------------------ XML in zip

    /** Links of a part: id → path inside the file. */
    private static Map<String, String> links(ZipFile zip, String part) throws IOException {
        Map<String, String> out = new HashMap<>();
        int slash = part.lastIndexOf('/');
        String rels = part.substring(0, slash) + "/_rels" + part.substring(slash) + ".rels";
        if (zip.getEntry(rels) == null) return out;
        Path folder = Path.of(part.substring(0, slash));
        for (Element e : children(parse(zip, rels))) {
            String t = e.getAttribute("Target");
            if (e.getAttribute("TargetMode").equals("External")) continue;
            try {
                out.put(e.getAttribute("Id"), t.startsWith("/") ? t.substring(1) : folder.resolve(t).normalize().toString().replace('\\', '/'));
            } catch (java.nio.file.InvalidPathException ex) {
                // not a part of this file
            }
        }
        return out;
    }

    private static byte[] bytes(ZipFile zip, String part) throws IOException {
        ZipEntry e = part == null ? null : zip.getEntry(part);
        if (e == null) return null;
        try (InputStream in = zip.getInputStream(e)) {
            byte[] b = in.readNBytes(MAX_PICTURE + 1);
            return b.length > MAX_PICTURE ? null : b;
        }
    }

    private static Element parse(ZipFile zip, String part) throws IOException {
        ZipEntry e = zip.getEntry(part);
        if (e == null) throw new IOException("no " + part);
        try (InputStream in = zip.getInputStream(e)) {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setNamespaceAware(true);
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true); // nothing is loaded from outside
            return f.newDocumentBuilder().parse(in).getDocumentElement();
        } catch (ParserConfigurationException | SAXException ex) {
            throw new IOException(ex);
        }
    }

    private static XMLStreamReader stream(InputStream in) throws XMLStreamException {
        XMLInputFactory f = XMLInputFactory.newInstance();
        f.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        f.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        return f.createXMLStreamReader(in);
    }

    private static List<Element> children(Element e) {
        List<Element> out = new ArrayList<>();
        if (e == null) return out;
        for (Node n = e.getFirstChild(); n != null; n = n.getNextSibling()) if (n instanceof Element x) out.add(x);
        return out;
    }

    private static Element child(Element e, String name) {
        return children(e).stream().filter(x -> x.getLocalName().equals(name)).findFirst().orElse(null);
    }

    /** By the name alone: Word puts its own prefix before every attribute. */
    private static String attr(Element e, String name) {
        if (e == null) return "";
        var a = e.getAttributes();
        for (int i = 0; i < a.getLength(); i++) if (name.equals(a.item(i).getLocalName())) return a.item(i).getNodeValue();
        return "";
    }
}
