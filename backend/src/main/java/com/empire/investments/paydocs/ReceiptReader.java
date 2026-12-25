package com.empire.investments.paydocs;

import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads a bank transfer receipt on the server (no outside service): the text of a PDF receipt, then the date,
 * amount, transaction ID, sender and beneficiary from the labels banks print ("Transaction Reference", "Sender",
 * "Beneficiary", ...). Photos have no text layer, so their details are typed in by hand.
 */
public final class ReceiptReader {

    private ReceiptReader() {}

    /** What could be read from a receipt. Any field may be null. */
    public record Parsed(String text, LocalDate date, Double amount, String reference, String sender, String beneficiary,
                         String direction, String party) {}

    /** Words that mark Empire's own name on a receipt: money to Empire is in, money from Empire is out. */
    static final Pattern EMPIRE = Pattern.compile("(?i)\\bempire\\b");

    public static String pdfText(byte[] bytes) {
        return pdfText(bytes, 5);
    }

    /** The text of the first pages of a PDF (blank if it has none, e.g. a scan). */
    public static String pdfText(byte[] bytes, int maxPages) {
        try {
            PdfReader reader = new PdfReader(bytes);
            try {
                PdfTextExtractor ex = new PdfTextExtractor(reader);
                StringBuilder sb = new StringBuilder();
                for (int i = 1; i <= Math.min(maxPages, reader.getNumberOfPages()); i++) sb.append(ex.getTextFromPage(i)).append('\n');
                return sb.toString();
            } finally {
                reader.close();
            }
        } catch (Exception | NoClassDefFoundError e) {
            return "";
        }
    }

    // ---------------------------------------------------------------- labels, most specific first

    private static final String SEP = "\\s*[:#\\-–]?\\s*";
    private static final List<String> REF_LABELS = List.of("transaction\\s*reference", "transaction\\s*ref(?:\\.|erence)?\\s*(?:no\\.?|number)?",
            "transaction\\s*id", "transaction\\s*(?:no\\.?|number)", "trans(?:action)?\\.?\\s*ref", "reference\\s*(?:no\\.?|number)",
            "ref(?:\\.|erence)?\\s*(?:no\\.?|number|id)", "session\\s*id", "reference", "receipt\\s*(?:no\\.?|number)", "rrn");
    private static final List<String> DATE_LABELS = List.of("transaction\\s*date(?:\\s*(?:and|&)\\s*time)?", "value\\s*date", "payment\\s*date",
            "date\\s*(?:and|&)\\s*time", "date\\s*paid", "date");
    private static final List<String> AMOUNT_LABELS = List.of("transaction\\s*amount", "amount\\s*paid", "amount\\s*sent", "total\\s*amount",
            "amount", "total");
    private static final List<String> SENDER_LABELS = List.of("sender(?:'?s)?\\s*name", "sender", "source\\s*account\\s*name", "debit\\s*account\\s*name",
            "originator(?:\\s*name)?", "payer(?:\\s*name)?", "paid\\s*by", "depositor(?:\\s*name)?", "from\\s*account\\s*name", "from");
    private static final List<String> BENEFICIARY_LABELS = List.of("beneficiary(?:'?s)?\\s*name", "beneficiary", "recipient(?:'?s)?\\s*name",
            "recipient", "receiver(?:'?s)?\\s*name", "receiver", "destination\\s*account\\s*name", "credit\\s*account\\s*name",
            "to\\s*account\\s*name", "paid\\s*to", "to");

    private static final Pattern REF_VALUE = Pattern.compile("([A-Za-z0-9][A-Za-z0-9/_\\-]{5,59})");
    private static final Pattern MONEY = Pattern.compile("(?i)(?:ngn|₦|naira|n)?\\s*([0-9]{1,3}(?:,[0-9]{3})+(?:\\.[0-9]{1,2})?|[0-9]{3,}(?:\\.[0-9]{1,2})?)");
    private static final Pattern MONEY_MARKED = Pattern.compile("(?i)(?:ngn|₦)\\s*([0-9]{1,3}(?:,[0-9]{3})+(?:\\.[0-9]{1,2})?|[0-9]+(?:\\.[0-9]{1,2})?)");
    private static final Pattern DATE_TEXT = Pattern.compile("(?i)\\b(\\d{4}-\\d{1,2}-\\d{1,2}"
            + "|\\d{1,2}[/.\\-]\\d{1,2}[/.\\-]\\d{4}"
            + "|\\d{1,2}(?:st|nd|rd|th)?[\\s\\-]+(?:jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec)[a-z]*\\.?,?[\\s\\-]+\\d{4}"
            + "|(?:jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec)[a-z]*\\.?[\\s\\-]+\\d{1,2}(?:st|nd|rd|th)?,?\\s+\\d{4})\\b");

    public static Parsed parse(String text) {
        String t = text == null ? "" : text.replace(' ', ' ').replace("\r", "");
        List<String> lines = new ArrayList<>();
        for (String l : t.split("\n")) if (!l.isBlank()) lines.add(l.trim().replaceAll("\\s+", " "));

        String ref = null;
        search:
        for (String label : REF_LABELS)
            for (String v : valuesAfter(lines, label)) {
                Matcher m = REF_VALUE.matcher(v);
                while (m.find()) {
                    String c = m.group(1);
                    if (c.chars().anyMatch(Character::isDigit)) { ref = c; break search; } // a real ID has digits
                }
            }

        LocalDate date = null;
        search:
        for (String label : DATE_LABELS)
            for (String v : valuesAfter(lines, label))
                if ((date = firstDate(v)) != null) break search;
        if (date == null) date = firstDate(t);

        Double amount = null;
        search:
        for (String label : AMOUNT_LABELS)
            for (String v : valuesAfter(lines, label)) {
                Matcher m = MONEY.matcher(v);
                if (m.find()) {
                    Double x = money(m.group(1));
                    if (x != null && x > 0) { amount = x; break search; }
                }
            }
        if (amount == null) {
            Matcher m = MONEY_MARKED.matcher(t);
            if (m.find()) amount = money(m.group(1));
        }

        String sender = null, beneficiary = null;
        search:
        for (String label : SENDER_LABELS)
            for (String v : valuesAfter(lines, label)) if ((sender = name(v)) != null) break search;
        search:
        for (String label : BENEFICIARY_LABELS)
            for (String v : valuesAfter(lines, label)) if ((beneficiary = name(v)) != null) break search;

        String direction = null, party = null;
        if (beneficiary != null && EMPIRE.matcher(beneficiary).find()) { direction = "IN"; party = sender; }
        else if (sender != null && EMPIRE.matcher(sender).find()) { direction = "OUT"; party = beneficiary; }
        else party = sender != null ? sender : beneficiary;
        return new Parsed(t, date, amount, ref, sender, beneficiary, direction, party);
    }

    /** Each text after the label on its line ("Sender: Ada Obi"), or the next line when the label stands alone. */
    static List<String> valuesAfter(List<String> lines, String label) {
        Pattern p = Pattern.compile("(?i)^(?:.*?\\b)?" + label + "(?![A-Za-z])" + SEP + "(.*)$");
        List<String> out = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            Matcher m = p.matcher(lines.get(i));
            if (!m.find()) continue;
            String v = m.group(1).trim();
            if (!v.isEmpty()) out.add(v);
            else if (i + 1 < lines.size()) out.add(lines.get(i + 1));
        }
        return out;
    }

    /** A person's or company's name: letters only, without account numbers or the bank in brackets. */
    static String name(String v) {
        if (v == null) return null;
        String s = v.replaceAll("\\(.*?\\)", " ").replaceAll("[|/].*$", " ").replaceAll("\\d{4,}.*$", " ")
                .replaceAll("[^A-Za-z.&'\\- ]", " ").replaceAll("\\s+", " ").trim();
        if (s.length() < 3 || !s.matches(".*[A-Za-z]{2,}.*")) return null;
        if (s.matches("(?i)(account|name|bank|amount|date|details?)")) return null;
        return s.length() > 120 ? s.substring(0, 120) : s;
    }

    static Double money(String s) {
        try {
            return Double.parseDouble(s.replace(",", ""));
        } catch (Exception e) {
            return null;
        }
    }

    private static final List<DateTimeFormatter> FORMATS = new ArrayList<>();
    static {
        for (String f : List.of("yyyy-M-d", "d/M/yyyy", "d-M-yyyy", "d.M.yyyy", "d MMM yyyy", "d MMMM yyyy", "d-MMM-yyyy", "d-MMMM-yyyy",
                "MMM d yyyy", "MMMM d yyyy"))
            FORMATS.add(new DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern(f).toFormatter(Locale.ENGLISH));
    }

    static LocalDate firstDate(String s) {
        Matcher m = DATE_TEXT.matcher(s);
        while (m.find()) {
            String d = m.group(1).replaceAll("(?i)(\\d)(st|nd|rd|th)", "$1").replace(",", " ").replaceAll("(?i)([a-z])\\.", "$1")
                    .replaceAll("(?i)\\bsept\\b", "Sep").replaceAll("\\s+", " ").trim();
            d = d.replaceAll("(?i)^(\\d{1,2})\\s*-\\s*([a-z]+)\\s*-\\s*(\\d{4})$", "$1-$2-$3");
            for (DateTimeFormatter f : FORMATS) {
                try {
                    LocalDate x = LocalDate.parse(d, f);
                    if (x.getYear() >= 2000 && x.getYear() <= 2100) return x;
                } catch (Exception ignored) {
                }
            }
        }
        return null;
    }
}
