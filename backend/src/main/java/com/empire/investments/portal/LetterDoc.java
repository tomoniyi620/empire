package com.empire.investments.portal;

import com.fasterxml.jackson.databind.JsonNode;
import com.lowagie.text.*;
import com.lowagie.text.pdf.*;

import java.awt.Color;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Empire's letterhead documents (the agreements, the request for quotation): a title, a reference line, then blocks of
 * text ({h, lvl} headings, {n, x} numbered clauses, {x} text, {b} bold lines, {table, widths} tables; a heading starting
 * "SCHEDULE " starts a new page) and a closing line. As a PDF to read (logo letterhead, the faded logo behind every
 * page, page numbers) or as a Word document built on Empire's Word layout (legal/agreement-shell.docx).
 */
final class LetterDoc {

    private LetterDoc() { }

    static final Color NAVY = new Color(0x0B, 0x1F, 0x3A);
    static final Color GOLD = new Color(0xC9, 0xA8, 0x4C);
    static final Color GREY = new Color(0x5A, 0x66, 0x78);

    /** The space after a clause number, none before punctuation ("Package: the ..."). */
    static String gap(String text) { return text.matches("^[:;,.].*") ? "" : "  "; }

    /** A table block's column widths ("widths": [3, 1, 1]), when it gives them for every column. */
    static float[] widths(Map<String, Object> b, int cols) {
        if (!(b.get("widths") instanceof List<?> l) || l.size() != cols) return null;
        float[] w = new float[cols];
        for (int i = 0; i < cols; i++) w[i] = ((Number) l.get(i)).floatValue();
        return w;
    }

    private static float sum(float[] w) { float t = 0; for (float x : w) t += x; return t; }

    /** As a PDF: header is the running header from page 2, closing the last line (green when green). */
    static byte[] pdf(byte[] logo, JsonNode st, String docTitle, String header, String metaLine, List<Map<String, Object>> blocks,
                      String closing, boolean green) {
        String company = st.path("companyName").asText("Empire International Limited");
        Font coName = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 15, NAVY);
        Font small = FontFactory.getFont(FontFactory.HELVETICA, 8.5f, GREY);
        Font title = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 18, NAVY);
        Font metaF = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 9.5f, Color.BLACK);
        Font head = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 11.5f, NAVY);
        Font head2 = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 10.5f, NAVY);
        Font body = FontFactory.getFont(FontFactory.HELVETICA, 9.5f, Color.BLACK);
        Font bold = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 9.5f, Color.BLACK);
        Font cell = FontFactory.getFont(FontFactory.HELVETICA, 8.5f, Color.BLACK);
        Font cellHead = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 8.5f, Color.WHITE);
        Font acc = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 9.5f, new Color(0x15, 0x6B, 0x2F));

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document doc = new Document(PageSize.A4, 50, 50, 50, 60);
        try {
            PdfWriter w = PdfWriter.getInstance(doc, out);
            String foot = company + " · " + st.path("rcNumber").asText("") + " · " + st.path("address").asText("");
            w.setPageEvent(new Pages(logo, header, foot, small));
            doc.open();

            PdfPTable lh = new PdfPTable(new float[]{1.2f, 6f});
            lh.setWidthPercentage(100);
            PdfPCell lc = new PdfPCell();
            lc.setBorder(Rectangle.NO_BORDER);
            if (logo != null) {
                Image im = Image.getInstance(logo);
                im.scaleToFit(58, 58);
                lc.addElement(im);
            }
            lh.addCell(lc);
            PdfPCell dc = new PdfPCell();
            dc.setBorder(Rectangle.NO_BORDER);
            dc.addElement(new Paragraph(company.toUpperCase(Locale.ROOT), coName));
            for (String line : List.of(st.path("rcNumber").asText(""), st.path("address").asText(""),
                    "Call or chat: " + st.path("phone").asText("") + " · Email: " + st.path("email").asText("")))
                if (!line.isBlank()) dc.addElement(new Paragraph(line, small));
            lh.addCell(dc);
            doc.add(lh);
            PdfPTable rule = new PdfPTable(1);
            rule.setWidthPercentage(100);
            PdfPCell rc = new PdfPCell();
            rc.setBorder(Rectangle.BOTTOM);
            rc.setBorderColorBottom(GOLD);
            rc.setBorderWidthBottom(1.5f);
            rc.setFixedHeight(6);
            rule.addCell(rc);
            doc.add(rule);

            Paragraph t = new Paragraph(docTitle, title);
            t.setSpacingBefore(14);
            doc.add(t);
            Paragraph meta = new Paragraph(metaLine, metaF);
            meta.setSpacingAfter(6);
            doc.add(meta);

            for (Map<String, Object> b : blocks) {
                if (b.containsKey("h")) {
                    boolean schedule = String.valueOf(b.get("h")).toUpperCase(Locale.ROOT).startsWith("SCHEDULE ");
                    if (schedule) doc.newPage();
                    Paragraph h = new Paragraph(String.valueOf(b.get("h")), "Heading2".equals(b.get("lvl")) ? head2 : head);
                    h.setSpacingBefore(schedule ? 0 : 9);
                    h.setSpacingAfter(3);
                    doc.add(h);
                } else if (b.containsKey("table")) {
                    List<List<String>> rows = (List<List<String>>) b.get("table");
                    if (rows.isEmpty()) continue;
                    int cols = rows.get(0).size();
                    PdfPTable tb = new PdfPTable(cols);
                    tb.setWidthPercentage(100);
                    tb.setSpacingBefore(3);
                    tb.setSpacingAfter(6);
                    float[] wd = widths(b, cols);
                    if (wd != null) tb.setWidths(wd);
                    else if (cols == 2) tb.setWidths(new float[]{2.2f, 4f});
                    tb.setHeaderRows(1);
                    for (int i = 0; i < rows.size(); i++)
                        for (int c = 0; c < cols; c++) {
                            String text = c < rows.get(i).size() ? rows.get(i).get(c) : "";
                            PdfPCell pc = new PdfPCell(new Phrase(text, i == 0 ? cellHead : c == 0 && cols == 2 ? bold : cell));
                            pc.setPadding(4);
                            pc.setBorderColor(new Color(0xC9, 0xCE, 0xD6));
                            if (i == 0) pc.setBackgroundColor(NAVY);
                            if (i > 0 && text.isEmpty()) pc.setMinimumHeight(cols > 2 ? 26 : 20);
                            tb.addCell(pc);
                        }
                    doc.add(tb);
                } else if (b.containsKey("b")) {
                    Paragraph para = new Paragraph(String.valueOf(b.get("b")), bold);
                    para.setSpacingBefore(5);
                    para.setSpacingAfter(2);
                    doc.add(para);
                } else {
                    Paragraph para = new Paragraph();
                    para.setLeading(12.5f);
                    String n = String.valueOf(b.getOrDefault("n", ""));
                    if (!n.isEmpty()) para.add(new Chunk(n + gap(String.valueOf(b.get("x"))), bold));
                    para.add(new Chunk(String.valueOf(b.get("x")), body));
                    para.setSpacingAfter(2);
                    doc.add(para);
                }
            }
            Paragraph a = new Paragraph(closing, green ? acc : bold);
            a.setSpacingBefore(12);
            doc.add(a);
            doc.close();
        } catch (DocumentException | IOException e) {
            throw new IllegalStateException("Could not make the PDF: " + docTitle, e);
        }
        return out.toByteArray();
    }

    /** Page furniture: the faded logo behind the text, a running header after page 1, and the footer with page numbers. */
    static final class Pages extends PdfPageEventHelper {
        private final byte[] logo;
        private final String header, footer;
        private final Font font;
        private Image mark;

        Pages(byte[] logo, String header, String footer, Font font) {
            this.logo = logo;
            this.header = header;
            this.footer = footer;
            this.font = font;
        }

        @Override
        public void onEndPage(PdfWriter w, Document d) {
            Rectangle page = d.getPageSize();
            try {
                if (logo != null) {
                    if (mark == null) {
                        mark = Image.getInstance(logo);
                        mark.scaleToFit(380, 380);
                    }
                    PdfContentByte under = w.getDirectContentUnder();
                    under.saveState();
                    PdfGState gs = new PdfGState();
                    gs.setFillOpacity(0.08f);
                    under.setGState(gs);
                    mark.setAbsolutePosition((page.getWidth() - mark.getScaledWidth()) / 2, (page.getHeight() - mark.getScaledHeight()) / 2);
                    under.addImage(mark);
                    under.restoreState();
                }
            } catch (DocumentException | IOException ignored) { }
            PdfContentByte cb = w.getDirectContent();
            if (w.getPageNumber() > 1)
                ColumnText.showTextAligned(cb, Element.ALIGN_LEFT, new Phrase(header, font), d.left(), page.getHeight() - 30, 0);
            cb.saveState();
            cb.setColorStroke(GOLD);
            cb.setLineWidth(0.8f);
            cb.moveTo(d.left(), 44);
            cb.lineTo(page.getWidth() - d.right(), 44);
            cb.stroke();
            cb.restoreState();
            ColumnText.showTextAligned(cb, Element.ALIGN_LEFT, new Phrase(footer, font), d.left(), 32, 0);
            ColumnText.showTextAligned(cb, Element.ALIGN_RIGHT, new Phrase("Page " + w.getPageNumber(), font), page.getWidth() - d.right(), 32, 0);
        }
    }

    static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    static String run(String text, boolean bold) {
        return "<w:r>" + (bold ? "<w:rPr><w:b/><w:bCs/></w:rPr>" : "") + "<w:t xml:space=\"preserve\">" + esc(text) + "</w:t></w:r>";
    }

    static String para(String style, String runs) {
        return "<w:p>" + (style == null ? "" : "<w:pPr><w:pStyle w:val=\"" + style + "\"/></w:pPr>") + runs + "</w:p>";
    }

    private static String table(List<List<String>> rows, float[] wd) {
        int cols = rows.get(0).size();
        StringBuilder t = new StringBuilder("<w:tbl><w:tblPr><w:tblW w:w=\"5000\" w:type=\"pct\"/><w:tblBorders>");
        for (String side : List.of("top", "left", "bottom", "right", "insideH", "insideV"))
            t.append("<w:").append(side).append(" w:val=\"single\" w:sz=\"4\" w:space=\"0\" w:color=\"C9CED6\"/>");
        t.append("</w:tblBorders><w:tblCellMar><w:top w:w=\"60\" w:type=\"dxa\"/><w:left w:w=\"90\" w:type=\"dxa\"/>")
                .append("<w:bottom w:w=\"60\" w:type=\"dxa\"/><w:right w:w=\"90\" w:type=\"dxa\"/></w:tblCellMar></w:tblPr><w:tblGrid>");
        int width = 9000;
        for (int c = 0; c < cols; c++)
            t.append("<w:gridCol w:w=\"").append(wd != null ? Math.round(width * wd[c] / sum(wd)) : cols == 2 ? (c == 0 ? 3300 : 5700) : width / cols).append("\"/>");
        t.append("</w:tblGrid>");
        for (int i = 0; i < rows.size(); i++) {
            t.append("<w:tr>").append(i == 0 ? "<w:trPr><w:tblHeader/></w:trPr>" : "<w:trPr><w:cantSplit/></w:trPr>");
            for (int c = 0; c < cols; c++) {
                String text = c < rows.get(i).size() ? rows.get(i).get(c) : "";
                t.append("<w:tc><w:tcPr>").append(i == 0 ? "<w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"0B1F3A\"/>" : "").append("</w:tcPr>")
                        .append("<w:p><w:r><w:rPr>").append(i == 0 || (c == 0 && cols == 2) ? "<w:b/><w:bCs/>" : "")
                        .append(i == 0 ? "<w:color w:val=\"FFFFFF\"/>" : "").append("<w:sz w:val=\"17\"/><w:szCs w:val=\"17\"/></w:rPr>")
                        .append("<w:t xml:space=\"preserve\">").append(esc(text)).append("</w:t></w:r></w:p></w:tc>");
            }
            t.append("</w:tr>");
        }
        return t.append("</w:tbl><w:p/>").toString();
    }

    /** As a Word document on Empire's Word layout (letterhead, header, footer and the logo watermark). */
    static byte[] docx(byte[] shell, JsonNode st, String docTitle, String metaLine, List<Map<String, Object>> blocks, String closing) throws IOException {
        if (shell == null) throw new IOException("The Word layout is missing");
        StringBuilder body = new StringBuilder();
        body.append(para(null, run(metaLine, true)));
        for (Map<String, Object> b : blocks) {
            if (b.containsKey("h")) {
                String h = String.valueOf(b.get("h"));
                if (h.toUpperCase(Locale.ROOT).startsWith("SCHEDULE ")) body.append("<w:p><w:r><w:br w:type=\"page\"/></w:r></w:p>");
                body.append(para("Heading2".equals(b.get("lvl")) ? "Heading2" : "Heading1", run(h, false)));
            } else if (b.containsKey("table")) {
                List<List<String>> rows = (List<List<String>>) b.get("table");
                if (!rows.isEmpty()) body.append(table(rows, widths(b, rows.get(0).size())));
            } else if (b.containsKey("b")) body.append(para(null, run(String.valueOf(b.get("b")), true)));
            else {
                String n = String.valueOf(b.getOrDefault("n", ""));
                body.append(para(null, (n.isEmpty() ? "" : run(n + gap(String.valueOf(b.get("x"))), true)) + run(String.valueOf(b.get("x")), false)));
            }
        }
        body.append("<w:p/>").append(para(null, run(closing, true)));
        Map<String, String> fill = Map.of(
                "{{TITLE}}", esc(docTitle),
                "{{CO_NAME}}", esc(st.path("companyName").asText("Empire International Limited").toUpperCase(Locale.ROOT)),
                "{{CO_RC}}", esc(st.path("rcNumber").asText("")),
                "{{CO_ADDRESS}}", esc(st.path("address").asText("")),
                "{{CO_CONTACT}}", esc("Call or chat: " + st.path("phone").asText("") + " · Email: " + st.path("email").asText("")));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(shell)); ZipOutputStream zo = new ZipOutputStream(out)) {
            ZipEntry e;
            while ((e = in.getNextEntry()) != null) {
                byte[] data = in.readAllBytes();
                String name = e.getName();
                if (name.equals("word/document.xml") || name.startsWith("word/header")) {
                    String xml = new String(data, StandardCharsets.UTF_8);
                    for (Map.Entry<String, String> r : fill.entrySet()) xml = xml.replace(r.getKey(), r.getValue());
                    xml = xml.replace("{{BODY}}", body);
                    data = xml.getBytes(StandardCharsets.UTF_8);
                }
                zo.putNextEntry(new ZipEntry(name));
                zo.write(data);
                zo.closeEntry();
            }
        }
        return out.toByteArray();
    }
}
