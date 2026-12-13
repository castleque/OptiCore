package com.winx.tools.preview.logic;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static com.winx.tools.preview.logic.Highlighter.Style.*;
import static org.junit.jupiter.api.Assertions.*;

/** Reading of documents, tables, texts, archives and photos for the quick look. */
class PreviewFilesTest {

    private static final String NS = "xmlns:w=\"w\" xmlns:a=\"a\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"";

    @TempDir Path dir;

    private Path zip(String name, String... parts) throws IOException {
        Path p = dir.resolve(name);
        try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(p))) {
            for (int i = 0; i < parts.length; i += 2) {
                z.putNextEntry(new ZipEntry(parts[i]));
                z.write(parts[i + 1].getBytes(StandardCharsets.UTF_8));
            }
        }
        return p;
    }

    @Test
    void wordDocument() throws Exception {
        Path p = zip("a.docx", "word/document.xml", "<w:document " + NS + "><w:body>"
                + "<w:p><w:pPr><w:pStyle w:val=\"Heading1\"/></w:pPr><w:r><w:t>Отчёт</w:t></w:r></w:p>"
                + "<w:p><w:pPr><w:numPr/></w:pPr><w:r><w:rPr><w:b/></w:rPr><w:t>жирно</w:t></w:r><w:hyperlink><w:r><w:rPr><w:b w:val=\"0\"/></w:rPr><w:t> нет</w:t></w:r></w:hyperlink></w:p>"
                + "<w:tbl><w:tr><w:tc><w:p><w:r><w:t>A</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>B</w:t></w:r></w:p></w:tc></w:tr></w:tbl>"
                + "<w:p><w:r><w:drawing><a:blip r:embed=\"x\"/></w:drawing></w:r></w:p></w:body></w:document>",
                "word/_rels/document.xml.rels", "<Relationships><Relationship Id=\"x\" Target=\"media/1.png\"/></Relationships>",
                "word/media/1.png", "PNG");
        List<OfficeReader.Block> b = OfficeReader.word(p).blocks();
        OfficeReader.Paragraph title = assertInstanceOf(OfficeReader.Paragraph.class, b.get(0));
        assertEquals("Отчёт", title.text());
        assertEquals(1, title.heading());
        OfficeReader.Paragraph item = assertInstanceOf(OfficeReader.Paragraph.class, b.get(1));
        assertTrue(item.bullet());
        assertTrue(item.runs().get(0).bold());
        assertFalse(item.runs().get(1).bold());
        assertEquals(List.of(List.of("A", "B")), assertInstanceOf(OfficeReader.Table.class, b.get(2)).rows());
        assertEquals("PNG", new String(assertInstanceOf(OfficeReader.Picture.class, b.get(4)).data(), StandardCharsets.UTF_8));
    }

    /** An XML file that tries to read other files of the computer is refused. */
    @Test
    void outsideEntitiesAreNotLoaded() throws Exception {
        Path p = zip("evil.docx", "word/document.xml", "<!DOCTYPE x [<!ENTITY e SYSTEM \"file:///C:/Windows/win.ini\">]><w:document " + NS + "><w:body>&e;</w:body></w:document>");
        assertThrows(IOException.class, () -> OfficeReader.word(p));
    }

    @Test
    void excelNumbersDatesAndText() throws Exception {
        Path p = zip("a.xlsx",
                "xl/workbook.xml", "<workbook " + NS + "><sheets><sheet name=\"Май\" r:id=\"1\"/><sheet name=\"скрыт\" state=\"hidden\" r:id=\"1\"/></sheets></workbook>",
                "xl/_rels/workbook.xml.rels", "<Relationships><Relationship Id=\"1\" Target=\"/xl/worksheets/s.xml\"/></Relationships>",
                "xl/sharedStrings.xml", "<sst><si><r><t>Ма</t></r><r><t>ша</t></r><rPh><t>no</t></rPh></si></sst>",
                "xl/styles.xml", "<styleSheet><numFmts><numFmt numFmtId=\"170\" formatCode=\"[Red]#,##0 &quot;days&quot;\"/></numFmts><cellXfs><xf numFmtId=\"0\"/><xf numFmtId=\"14\"/><xf numFmtId=\"170\"/></cellXfs></styleSheet>",
                "xl/worksheets/s.xml", "<worksheet><sheetData><row r=\"2\"><c r=\"A2\" t=\"s\"><v>0</v></c><c r=\"C2\" s=\"1\"><v>45000</v></c><c r=\"D2\" s=\"2\"><v>0.30000000000000004</v></c></row></sheetData></worksheet>");
        List<OfficeReader.Sheet> s = OfficeReader.excel(p);
        assertEquals(1, s.size());
        assertEquals(List.of("", "", "", ""), s.get(0).rows().get(0));
        assertEquals(List.of("Маша", "", "15.03.2023", "0.3"), s.get(0).rows().get(1));
        assertEquals(54, OfficeReader.column("BC12"));
        assertEquals("06:00", OfficeReader.number("0.25", true, false));
    }

    @Test
    void textInAnyEncoding() throws Exception {
        Path p = dir.resolve("a.txt");
        Files.write(p, "Привет\r\nмир".getBytes(Charset.forName("windows-1251")));
        assertEquals(List.of("Привет", "мир"), TextFile.read(p).lines());
        Files.write(p, "\uFEFFПривет".getBytes(StandardCharsets.UTF_16LE));
        assertEquals(List.of("Привет"), TextFile.read(p).lines());
        assertFalse(TextFile.looksBinary(p));
        Files.writeString(p, "Привет");
        assertEquals("UTF-8", TextFile.read(p).charset());
        Files.write(p, new byte[]{1, 0, 2});
        assertTrue(TextFile.looksBinary(p));
    }

    private static Highlighter.Style styleOf(String word, List<Highlighter.Piece> line) {
        return line.stream().filter(x -> x.text().contains(word)).findFirst().orElseThrow().style();
    }

    @Test
    void codeIsColouredAndNothingIsLost() {
        List<String> code = List.of("public int x = 42; // note", "String s = \"a \\\" // b\"; /* one", "two */ return x;");
        List<List<Highlighter.Piece>> h = Highlighter.highlight(code, Highlighter.language("java"));
        for (int i = 0; i < code.size(); i++) {
            assertEquals(code.get(i), String.join("", h.get(i).stream().map(Highlighter.Piece::text).toList()));
        }
        assertEquals(WORD, styleOf("public", h.get(0)));
        assertEquals(NUMBER, styleOf("42", h.get(0)));
        assertEquals(COMMENT, styleOf("note", h.get(0)));
        assertEquals(STRING, styleOf("// b", h.get(1)));
        assertEquals(COMMENT, styleOf("two", h.get(2)));
        assertEquals(WORD, styleOf("return", h.get(2)));
        assertEquals(WORD, styleOf("SELECT", Highlighter.highlight(List.of("SELECT a"), Highlighter.language("sql")).get(0)));
        assertEquals(TAG, styleOf("<a", Highlighter.highlight(List.of("<a href='x'>don't</a>"), Highlighter.language("html")).get(0)));
    }

    @Test
    void archiveLists() throws Exception {
        ArchiveList a = ArchiveList.read(zip("a.zip", "папка/файл.txt", "привет"));
        assertEquals(List.of(new ArchiveList.Entry("папка/файл.txt", 12)), a.entries());
        assertEquals(new ArchiveList.Entry("Мои файлы/", 0), ArchiveList.line("drwxrwxrwx  0 0      0           0 дек 13 01:07 Мои файлы"));
        assertEquals(new ArchiveList.Entry("a  b.txt", 13), ArchiveList.line("-rw-rw-rw-  0 0      0          13 Dec 13  2025 a  b.txt"));
        assertNull(ArchiveList.line("tar.exe: Error"));
    }

    @Test
    void photoTurnedByThePhone() {
        byte[] jpeg = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE1, 0, 34, 'E', 'x', 'i', 'f', 0, 0,
                'M', 'M', 0, 42, 0, 0, 0, 8, 0, 1, 1, 0x12, 0, 3, 0, 0, 0, 1, 0, 6, 0, 0, 0, 0, 0, 0};
        assertEquals(6, ImageFile.orientation(jpeg));
        assertEquals(1, ImageFile.orientation(new byte[]{1, 2, 3, 4, 5}));
    }

    @Test
    void kinds() {
        assertEquals(FileKind.IMAGE, FileKind.of(Path.of("a.JPG")));
        assertEquals(FileKind.TEXT, FileKind.of(Path.of("Dockerfile")));
        assertEquals(FileKind.TEXT, FileKind.of(Path.of("a.ts")));
        assertEquals(FileKind.ARCHIVE, FileKind.of(Path.of("a.rar")));
        assertEquals(FileKind.OTHER, FileKind.of(Path.of("a.exe")));
        assertEquals(FileKind.FOLDER, FileKind.of(dir));
    }
}
