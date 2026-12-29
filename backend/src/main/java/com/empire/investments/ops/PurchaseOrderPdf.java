package com.empire.investments.ops;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static com.empire.investments.ops.MarketingDocs.esc;

/**
 * A purchase order as a PDF, made by the app (for emailing it to the supplier when it is sent): the same content as
 * the staff print page's purchase order (letterhead, supplier, lines, totals, payment terms, notes, signatures).
 */
final class PurchaseOrderPdf {

    private PurchaseOrderPdf() {}

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);

    static String s(Map<String, Object> r, String k) { return r == null || r.get(k) == null ? "" : String.valueOf(r.get(k)).trim(); }

    static String date(String v) {
        if (v == null || v.isBlank()) return "";
        try { return LocalDate.parse(v.length() >= 10 ? v.substring(0, 10) : v).format(DATE); } catch (Exception e) { return v; }
    }

    static String money(Object v) {
        double d = MarketingDocs.n(v);
        return v == null || String.valueOf(v).isBlank() ? "" : "₦" + String.format(Locale.ENGLISH, "%,.2f", d).replace(".00", "");
    }

    /** signer: the name of whoever authorised it (blank for a draft or cancelled order). */
    static byte[] make(Map<String, Object> po, Map<String, Object> sup, List<Map<String, Object>> lines, JsonNode set, String signer) {
        return MarketingDocs.render(html(po, sup, lines, set, signer));
    }

    static String html(Map<String, Object> po, Map<String, Object> sup, List<Map<String, Object>> lines, JsonNode set, String signer) {
        String company = set.path("companyName").asText("Empire International Limited");
        String address = set.path("address").asText("");
        StringBuilder h = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?><html><head><meta charset=\"UTF-8\"/><style>")
                .append("""
                        @page { size: A4; margin: 16mm 14mm; }
                        body { font-family: 'Inter'; font-size: 10.5px; line-height: 15px; color: #111827; }
                        .head { border-bottom: 2px solid #0A1F3C; padding-bottom: 8px; margin-bottom: 12px; }
                        .co { font-size: 14px; font-weight: 700; color: #0A1F3C; }
                        .grey { color: #4B5563; }
                        .title { font-size: 19px; font-weight: 800; letter-spacing: 1px; color: #0A1F3C; text-align: right; }
                        table.f { border-collapse: collapse; margin-bottom: 12px; }
                        table.f td { padding: 1px 10px 1px 0; vertical-align: top; }
                        table.f td.k { color: #6B7280; width: 120px; }
                        table.f td.v { font-weight: 600; }
                        table.l { width: 100%; border-collapse: collapse; margin-bottom: 10px; }
                        table.l th { background: #0A1F3C; color: #fff; font-weight: 600; text-align: left; padding: 5px 6px; }
                        table.l td { border-bottom: 1px solid #E5E7EB; padding: 5px 6px; vertical-align: top; }
                        .r { text-align: right; }
                        table.t { border-collapse: collapse; margin-left: auto; margin-bottom: 12px; }
                        table.t td { padding: 2px 0 2px 18px; }
                        table.t tr.b td { font-weight: 700; color: #0A1F3C; border-top: 1px solid #D1D5DB; }
                        .sig { margin-top: 26px; }
                        .line { border-top: 1px solid #9CA3AF; display: inline-block; min-width: 230px; padding-top: 2px; }
                        .tag { margin-top: 26px; text-align: center; color: #A0561C; font-size: 9.5px; font-weight: 700; }
                        """).append("</style></head><body>");
        h.append("<table class=\"head\" style=\"width:100%;border-collapse:collapse;\"><tr><td style=\"width:62px;vertical-align:top;\">");
        String logo = MarketingDocs.logo();
        if (!logo.isEmpty()) h.append("<img src=\"").append(logo).append("\" style=\"width:54px;height:50px;\"/>");
        h.append("</td><td style=\"vertical-align:top;\"><div class=\"co\">").append(esc(company)).append("</div><div class=\"grey\">").append(esc(address))
                .append("</div><div class=\"grey\">Phone: ").append(esc(set.path("phone").asText(""))).append(" | Email: ").append(esc(set.path("email").asText("")))
                .append(set.path("rcNumber").asText("").isEmpty() ? "" : " | " + esc(set.path("rcNumber").asText("")))
                .append("</div></td><td class=\"title\" style=\"vertical-align:top;\">PURCHASE ORDER</td></tr></table>");
        String contact = String.join("  |  ", List.of(s(sup, "phone"), s(sup, "email")).stream().filter(x -> !x.isEmpty()).toList());
        h.append(fields(new String[][]{{"PO number", s(po, "po_no")}, {"PO date", date(s(po, "po_date"))}, {"Supplier", s(po, "supplier")},
                {"Supplier contact", s(sup, "contact_person")}, {"Supplier phone / email", contact}, {"Supplier address", s(sup, "address")},
                {"Deliver to", address}, {"Expected delivery", date(s(po, "expected_delivery"))}}));
        h.append("<table class=\"l\"><tr><th>No.</th><th>Item code</th><th>Description</th><th>Brand / model</th><th class=\"r\">Qty</th>")
                .append("<th class=\"r\">Unit cost (₦)</th><th class=\"r\">Line total (₦)</th></tr>");
        if (lines.isEmpty()) h.append("<tr><td colspan=\"7\" class=\"grey\">No lines yet.</td></tr>");
        int i = 0;
        for (Map<String, Object> l : lines)
            h.append("<tr><td>").append(++i).append("</td><td>").append(esc(s(l, "item_code"))).append("</td><td>").append(esc(s(l, "description")))
                    .append("</td><td>").append(esc(s(l, "brand_model_ordered"))).append("</td><td class=\"r\">").append(esc(qty(l.get("qty_ordered"))))
                    .append("</td><td class=\"r\">").append(money(l.get("unit_cost_used"))).append("</td><td class=\"r\">").append(money(l.get("line_total_excl_vat"))).append("</td></tr>");
        h.append("</table>");
        h.append("<table class=\"t\"><tr><td>Subtotal excl. VAT</td><td class=\"r\">").append(money(po.get("subtotal_excl_vat")))
                .append("</td></tr><tr><td>VAT</td><td class=\"r\">").append(money(po.get("vat")))
                .append("</td></tr><tr class=\"b\"><td>TOTAL</td><td class=\"r\">").append(money(po.get("total_incl_vat"))).append("</td></tr></table>");
        long dep = Math.round(set.path("supplierDepositPct").asDouble(0.7) * 100);
        h.append(fields(new String[][]{{"Payment terms", dep + "% on release of the goods, balance within " + set.path("supplierCreditDays").asInt(30) + " days of delivery"},
                {"Notes", "Goods must be new, genuine and in original packaging, with the serial number of every panel, inverter and battery on the delivery note."}}));
        h.append("<div class=\"sig\"><div>Authorised by (Empire):</div>");
        if (signer == null || signer.isBlank()) h.append("<div>____________________    Date: ____________</div>");
        else h.append("<div class=\"grey\" style=\"font-style:italic;font-size:9.5px;\">Signed electronically</div><div class=\"line\">").append(esc(signer))
                .append("    Date: ").append(date(s(po, "po_date"))).append("</div>");
        h.append("</div><div class=\"sig\">Accepted by (Supplier): ____________________    Date: ____________</div>");
        h.append("<div class=\"tag\">").append(esc(MarketingDocs.MOTTO)).append("</div></body></html>");
        return h.toString();
    }

    private static String qty(Object v) {
        if (v == null) return "";
        double d = MarketingDocs.n(v);
        return d == Math.rint(d) ? String.valueOf((long) d) : String.valueOf(d);
    }

    private static String fields(String[][] rows) {
        StringBuilder t = new StringBuilder("<table class=\"f\">");
        for (String[] r : rows)
            t.append("<tr><td class=\"k\">").append(esc(r[0])).append("</td><td class=\"v\">").append(r[1] == null || r[1].isBlank() ? "—" : esc(r[1])).append("</td></tr>");
        return t.append("</table>").toString();
    }
}
