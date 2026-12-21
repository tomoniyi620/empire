package com.empire.investments.service;

import com.empire.investments.model.Invoice;
import com.empire.investments.model.InvoiceLineItem;
import com.lowagie.text.*;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.time.format.DateTimeFormatter;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class InvoicePdfService {

    private static final Color NAVY = new Color(0x0A, 0x1F, 0x44);
    private static final Color GOLD = new Color(0xC9, 0xA8, 0x4C);
    private static final Color LIGHT = new Color(0xF5, 0xF5, 0xF5);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd MMM yyyy");

    /** Empire's tagline, the footer of every document. */
    public static final String TAGLINE = "Powering Progress. Moving Possibilities. Building Legacies.";

    private final ContentService contentService;

    public byte[] generate(Invoice invoice) {
        Map<String, String> contact = contentService.getSection("contact");
        Map<String, String> footer = contentService.getSection("footer");
        String companyName = footer.getOrDefault("site_title", "Empire International Limited");

        Font h1 = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 22, NAVY);
        Font h2 = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 12, NAVY);
        Font gold = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 10, GOLD);
        Font body = FontFactory.getFont(FontFactory.HELVETICA, 10, Color.DARK_GRAY);
        Font bold = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 10, Color.DARK_GRAY);
        Font white = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 10, Color.WHITE);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document doc = new Document(PageSize.A4, 40, 40, 40, 40);
        PdfWriter.getInstance(doc, out);
        // Empire's tagline as the footer of every page
        HeaderFooter tagline = new HeaderFooter(new Phrase(TAGLINE, FontFactory.getFont(FontFactory.HELVETICA_BOLD, 9, NAVY)), false);
        tagline.setAlignment(Element.ALIGN_CENTER);
        tagline.setBorder(Rectangle.TOP);
        tagline.setBorderColor(GOLD);
        doc.setFooter(tagline);
        doc.open();

        // Header: company on the left, invoice meta on the right
        PdfPTable header = new PdfPTable(2);
        header.setWidthPercentage(100);
        PdfPCell company = noBorder();
        company.addElement(new Paragraph(companyName, h2));
        addIfPresent(company, contact.get("address"), body);
        addIfPresent(company, contact.get("phone"), body);
        addIfPresent(company, contact.get("email"), body);
        header.addCell(company);

        PdfPCell meta = noBorder();
        Paragraph title = new Paragraph("INVOICE", h1);
        title.setAlignment(Element.ALIGN_RIGHT);
        meta.addElement(title);
        meta.addElement(right(invoice.getInvoiceNumber(), gold));
        meta.addElement(right("Issued: " + invoice.getIssueDate().format(DATE), body));
        if (invoice.getDueDate() != null) meta.addElement(right("Due: " + invoice.getDueDate().format(DATE), body));
        meta.addElement(right("Status: " + invoice.getStatus(), bold));
        header.addCell(meta);
        doc.add(header);

        // Bill to
        Paragraph billTo = new Paragraph("BILL TO", gold);
        billTo.setSpacingBefore(20);
        doc.add(billTo);
        doc.add(new Paragraph(invoice.getClientName(), bold));
        if (notBlank(invoice.getClientAddress())) doc.add(new Paragraph(invoice.getClientAddress(), body));
        if (notBlank(invoice.getClientEmail())) doc.add(new Paragraph(invoice.getClientEmail(), body));

        // Line items
        PdfPTable table = new PdfPTable(new float[]{5, 1.2f, 2, 2});
        table.setWidthPercentage(100);
        table.setSpacingBefore(20);
        for (String h : new String[]{"Description", "Qty", "Unit Price", "Amount"}) {
            PdfPCell c = new PdfPCell(new Phrase(h, white));
            c.setBackgroundColor(NAVY);
            c.setPadding(6);
            c.setBorder(Rectangle.NO_BORDER);
            if (!h.equals("Description")) c.setHorizontalAlignment(Element.ALIGN_RIGHT);
            table.addCell(c);
        }
        String cur = invoice.getCurrency();
        boolean shade = false;
        for (InvoiceLineItem item : invoice.getItems()) {
            Color bg = shade ? LIGHT : Color.WHITE;
            table.addCell(itemCell(item.getDescription(), body, bg, Element.ALIGN_LEFT));
            table.addCell(itemCell(qty(item.getQuantity()), body, bg, Element.ALIGN_RIGHT));
            table.addCell(itemCell(money(cur, item.getUnitPrice()), body, bg, Element.ALIGN_RIGHT));
            table.addCell(itemCell(money(cur, item.getAmount()), body, bg, Element.ALIGN_RIGHT));
            shade = !shade;
        }
        doc.add(table);

        // Totals
        PdfPTable totals = new PdfPTable(new float[]{3, 2});
        totals.setWidthPercentage(45);
        totals.setHorizontalAlignment(Element.ALIGN_RIGHT);
        totals.setSpacingBefore(10);
        totalRow(totals, "Subtotal", money(cur, invoice.getSubtotal()), body, null);
        if (invoice.getTaxRate().signum() > 0) {
            totalRow(totals, "Tax (" + qty(invoice.getTaxRate()) + "%)", money(cur, invoice.getTaxAmount()), body, null);
        }
        totalRow(totals, "TOTAL", money(cur, invoice.getTotal()), white, NAVY);
        doc.add(totals);

        if (notBlank(invoice.getNotes())) {
            Paragraph notesTitle = new Paragraph("NOTES", gold);
            notesTitle.setSpacingBefore(25);
            doc.add(notesTitle);
            doc.add(new Paragraph(invoice.getNotes(), body));
        }

        Paragraph thanks = new Paragraph("Thank you for your business.", gold);
        thanks.setSpacingBefore(30);
        thanks.setAlignment(Element.ALIGN_CENTER);
        doc.add(thanks);

        doc.close();
        return out.toByteArray();
    }

    private static PdfPCell noBorder() {
        PdfPCell c = new PdfPCell();
        c.setBorder(Rectangle.NO_BORDER);
        return c;
    }

    private static Paragraph right(String text, Font font) {
        Paragraph p = new Paragraph(text, font);
        p.setAlignment(Element.ALIGN_RIGHT);
        return p;
    }

    private static void addIfPresent(PdfPCell cell, String text, Font font) {
        if (notBlank(text)) cell.addElement(new Paragraph(text, font));
    }

    private static PdfPCell itemCell(String text, Font font, Color bg, int align) {
        PdfPCell c = new PdfPCell(new Phrase(text, font));
        c.setBackgroundColor(bg);
        c.setPadding(6);
        c.setBorder(Rectangle.NO_BORDER);
        c.setHorizontalAlignment(align);
        return c;
    }

    private static void totalRow(PdfPTable t, String label, String value, Font font, Color bg) {
        for (int i = 0; i < 2; i++) {
            PdfPCell c = new PdfPCell(new Phrase(i == 0 ? label : value, font));
            c.setBorder(Rectangle.NO_BORDER);
            c.setPadding(5);
            c.setHorizontalAlignment(Element.ALIGN_RIGHT);
            if (bg != null) c.setBackgroundColor(bg);
            t.addCell(c);
        }
    }

    private static String money(String currency, BigDecimal v) {
        return currency + " " + new DecimalFormat("#,##0.00").format(v);
    }

    private static String qty(BigDecimal v) {
        return v.stripTrailingZeros().toPlainString();
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }
}
