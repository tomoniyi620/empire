package com.empire.investments.assistant;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.core.JsonValue;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.models.messages.*;
import com.empire.investments.model.User;
import com.empire.investments.ops.OpsAccess;
import com.empire.investments.ops.OpsSchema;
import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The staff assistant ("Ask Empire"), powered by Claude. It answers questions about the app and how to do a task, and
 * drafts records (a lead, a quote, a leave request, an inspection ...) that open in the normal form, filled in, for the
 * staff member to check and save. It never saves, changes or deletes anything itself, and it is given no business
 * data: only the app's tabs and fields the person may use, and what they type.
 *
 * The Anthropic API key is read from anthropic.api-key / ANTHROPIC_API_KEY, or the file anthropic.api-key-file (by
 * default /root/.anthropic-key), when needed, so adding the file needs no restart. Without a key the assistant is off.
 */
@Service
public class StaffAssistant {

    private static final Logger log = LoggerFactory.getLogger(StaffAssistant.class);

    static final String MODEL = "claude-opus-5-5";
    static final int MAX_TURNS = 20, MAX_CHARS = 4000, PER_HOUR = 60;

    private final OpsSchema schema;
    private final OpsAccess access;
    private final com.empire.investments.ops.OpsService ops;
    /** Prices and keeps every call (absent in tests). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    ClaudeMeter meter;
    private final String key;
    private final String keyFile;
    private volatile AnthropicClient client;
    private volatile String clientKey = "";
    private final Map<String, Deque<Instant>> recent = new ConcurrentHashMap<>();

    public StaffAssistant(OpsSchema schema, OpsAccess access, com.empire.investments.ops.OpsService ops,
                          @Value("${anthropic.api-key:${ANTHROPIC_API_KEY:}}") String key,
                          @Value("${anthropic.api-key-file:${ANTHROPIC_API_KEY_FILE:/root/.anthropic-key}}") String keyFile) {
        this.schema = schema;
        this.access = access;
        this.ops = ops;
        this.key = key == null ? "" : key.trim();
        this.keyFile = keyFile;
    }

    /** One turn of the conversation as the app sends it. */
    public record Turn(String role, String text) {}

    /** A record drafted for the person to check: the tab, the app it opens in, and the fields filled in. */
    public record Draft(String sheet, String title, String app, Map<String, Object> fields, String summary) {}

    public record Reply(String text, Draft draft) {}

    String apiKey() {
        if (!key.isEmpty()) return clean(key);
        try {
            Path p = Path.of(keyFile);
            if (Files.isReadable(p)) return clean(Files.readString(p, StandardCharsets.UTF_8));
        } catch (Exception ignored) { /* no key file */ }
        return "";
    }

    static String clean(String raw) {
        if (raw == null) return "";
        return raw.replace("\uFEFF", "").trim().replaceAll("[^\\x21-\\x7E]", "");
    }

    public boolean configured() { return !apiKey().isEmpty(); }

    /** Admins turn the assistant on and off for staff (setting "assistantEnabled", on unless turned off). Admins always have it. */
    public boolean enabled() {
        return ops == null || !"No".equalsIgnoreCase(ops.settings().path("assistantEnabled").asText("Yes").trim());
    }

    public void setEnabled(User user, boolean on) {
        if (!access.isAdmin(user)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Admins only");
        ops.saveSettings(Map.of("assistantEnabled", on ? "Yes" : "No"), user);
        log.info("Admin {} turned the staff assistant {}", user.getUsername(), on ? "on" : "off");
    }

    public static boolean allowed(User user) {
        return user != null && (user.getRole() == User.Role.STAFF || user.getRole() == User.Role.ADMIN || user.getRole() == User.Role.SUPER_ADMIN);
    }

    AnthropicClient client() {
        String k = apiKey();
        if (k.isEmpty()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "The assistant is not set up yet: an admin needs to add the Claude API key");
        if (client == null || !k.equals(clientKey)) {
            synchronized (this) {
                if (client == null || !k.equals(clientKey)) {
                    client = AnthropicOkHttpClient.builder().apiKey(k).timeout(Duration.ofSeconds(120)).maxRetries(2).build();
                    clientKey = k;
                }
            }
        }
        return client;
    }

    void rateLimit(User user) {
        Deque<Instant> q = recent.computeIfAbsent(user.getUsername(), u -> new ArrayDeque<>());
        synchronized (q) {
            Instant cut = Instant.now().minus(Duration.ofHours(1));
            while (!q.isEmpty() && q.peekFirst().isBefore(cut)) q.pollFirst();
            if (q.size() >= PER_HOUR)
                throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "You have asked a lot this hour. Please try again a little later.");
            q.addLast(Instant.now());
        }
    }

    public Reply chat(User user, List<Turn> turns) {
        if (!allowed(user)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "The assistant is for staff");
        // the switch turns it off for staff; admins and super admins can always use it
        if (!enabled() && !access.isAdmin(user)) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "The assistant has been turned off by an admin");
        List<Turn> t = tidy(turns);
        if (t.isEmpty() || !"user".equals(t.get(t.size() - 1).role()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Type a question");
        String found = personalDetail(t);
        if (found != null)
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Please remove the " + found
                    + " and ask again. To keep customers' and staff's details private, Ask Empire never sends phone numbers, emails, bank, BVN, NIN or card numbers. Type them into the form yourself.");
        rateLimit(user);
        MessageCreateParams params = params(user, t, true);
        Message m;
        try {
            m = client().messages().create(params);
        } catch (AnthropicServiceException e) {
            if (e.statusCode() == 400 && String.valueOf(e.getMessage()).contains("fallback")) {
                m = client().messages().create(params(user, t, false)); // fallbacks not accepted: ask without them
            } else {
                log.warn("Assistant call failed for {}: HTTP {}", user.getUsername(), e.statusCode());
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, e.statusCode() == 401
                        ? "The Claude API key is not valid: an admin needs to check it"
                        : "The assistant could not answer just now. Please try again.");
            }
        } catch (ResponseStatusException e) {
            throw e;
        } catch (Exception e) {
            log.warn("Assistant call failed for {}: {}", user.getUsername(), e.getClass().getSimpleName());
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "The assistant could not answer just now. Please try again.");
        }
        if (meter != null) meter.record(user, "Ask Empire", m);
        return read(user, m);
    }

    private static final java.util.regex.Pattern EMAIL = java.util.regex.Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    private static final java.util.regex.Pattern PHONE = java.util.regex.Pattern.compile("(?<!\\d)(\\+?234[\\s-]?|0)[789][01]\\d([\\s-]?\\d){7}(?!\\d)");
    private static final java.util.regex.Pattern LONG_NUMBER = java.util.regex.Pattern.compile("(?<![\\d-])\\d([\\s-]?\\d){9,18}(?![\\d-])");

    /**
     * What personal detail a question holds, if any (customers' or staff's): an email address, a phone number, or a long
     * number such as a bank account (10 digits), BVN or NIN (11) or card (13 to 19). Null when there is none. Only what
     * the person typed is checked; dates such as 2027-01-05 and money amounts are not long numbers.
     */
    static String personalDetail(List<Turn> turns) {
        for (Turn x : turns) {
            if (!"user".equals(x.role())) continue;
            String s = x.text();
            if (EMAIL.matcher(s).find()) return "email address";
            if (PHONE.matcher(s).find()) return "phone number";
            java.util.regex.Matcher m = LONG_NUMBER.matcher(s);
            while (m.find()) {
                String digits = m.group().replaceAll("\\D", "");
                if (digits.length() >= 10) return "account, BVN, NIN or card number";
            }
        }
        return null;
    }

    /** The last turns, user and assistant only, each cut to a sensible length, starting with the user. */
    static List<Turn> tidy(List<Turn> turns) {
        List<Turn> out = new ArrayList<>();
        if (turns == null) return out;
        for (Turn x : turns) {
            if (x == null || x.text() == null || x.text().isBlank()) continue;
            String role = "assistant".equals(x.role()) ? "assistant" : "user";
            String text = x.text().length() > MAX_CHARS ? x.text().substring(0, MAX_CHARS) : x.text();
            if (!out.isEmpty() && out.get(out.size() - 1).role().equals(role)) {
                Turn last = out.remove(out.size() - 1);
                out.add(new Turn(role, last.text() + "\n\n" + text));
            } else out.add(new Turn(role, text));
        }
        while (out.size() > MAX_TURNS) out.remove(0);
        while (!out.isEmpty() && !"user".equals(out.get(0).role())) out.remove(0);
        return out;
    }

    MessageCreateParams params(User user, List<Turn> turns, boolean fallbacks) {
        MessageCreateParams.Builder b = MessageCreateParams.builder()
                .model(MODEL)
                .maxTokens(8000L)
                .systemOfTextBlockParams(List.of(
                        TextBlockParam.builder().text(GUIDE).build(),
                        TextBlockParam.builder().text(tabsFor(user)).cacheControl(CacheControlEphemeral.builder().build()).build(),
                        TextBlockParam.builder().text(aboutUser(user)).build()))
                .thinking(ThinkingConfigAdaptive.builder().build())
                .outputConfig(OutputConfig.builder().effort(OutputConfig.Effort.MEDIUM).build())
                .addTool(draftTool());
        if (fallbacks) {
            b.putAdditionalHeader("anthropic-beta", "server-side-fallback-2026-07-01");
            b.putAdditionalBodyProperty("fallbacks", JsonValue.from("default"));
        }
        for (Turn x : turns) {
            if ("assistant".equals(x.role())) b.addAssistantMessage(x.text());
            else b.addUserMessage(x.text());
        }
        return b.build();
    }

    private static Tool draftTool() {
        return Tool.builder()
                .name("draft_record")
                .description("Prepare a new record for the staff member to check in the app's form. Nothing is saved: "
                        + "they review it, change what they need and press Save themselves. Use only a tab listed as "
                        + "editable for them, and only its field keys. For a choice field use one of its options exactly.")
                .inputSchema(Tool.InputSchema.builder()
                        .properties(Tool.InputSchema.Properties.builder()
                                .putAdditionalProperty("sheet", JsonValue.from(Map.of("type", "string",
                                        "description", "The tab's name, e.g. Leads or HR_Leave")))
                                .putAdditionalProperty("fields", JsonValue.from(Map.of("type", "object",
                                        "description", "Field key to value. Dates as YYYY-MM-DD, money and numbers as plain numbers.",
                                        "additionalProperties", Map.of("type", List.of("string", "number")))))
                                .putAdditionalProperty("summary", JsonValue.from(Map.of("type", "string",
                                        "description", "One short line saying what the draft is")))
                                .build())
                        .required(List.of("sheet", "fields", "summary"))
                        .build())
                .build();
    }

    private Reply read(User user, Message m) {
        StopReason why = m.stopReason().orElse(StopReason.END_TURN);
        if (StopReason.REFUSAL.equals(why)) return new Reply("Sorry, I can't help with that one. Please ask your manager or an admin.", null);
        StringBuilder text = new StringBuilder();
        Draft draft = null;
        for (ContentBlock c : m.content()) {
            if (c.isText()) text.append(c.asText().text());
            else if (c.isToolUse() && "draft_record".equals(c.asToolUse().name()) && draft == null) {
                try {
                    draft = draft(user, c.asToolUse()._input().convert(Map.class));
                } catch (Exception e) {
                    draft = null;
                }
            }
        }
        String out = text.toString().trim();
        if (draft == null && out.isEmpty()) out = StopReason.MAX_TOKENS.equals(why)
                ? "That needs a longer answer than I can give here. Could you ask about one part at a time?"
                : "Sorry, I could not put that together. Could you say it another way?";
        if (draft != null && out.isEmpty()) out = "Here is a draft for you to check: " + draft.summary();
        return new Reply(out, draft);
    }

    /** Keeps only what the person may enter: an editable tab, its input fields, and choices from its options. */
    @SuppressWarnings("unchecked")
    Draft draft(User user, Map<String, Object> in) {
        String sheet = String.valueOf(in.getOrDefault("sheet", ""));
        if (!schema.exists(sheet) || !access.canEdit(user, sheet)) return null;
        JsonNode sh = schema.sheet(sheet);
        Map<String, JsonNode> cols = new LinkedHashMap<>();
        for (JsonNode c : sh.path("columns")) if (c.path("input").asBoolean(false)) cols.put(c.path("key").asText(), c);
        Map<String, Object> fields = new LinkedHashMap<>();
        Object f = in.get("fields");
        if (f instanceof Map<?, ?> given) {
            for (Map.Entry<?, ?> e : given.entrySet()) {
                JsonNode c = cols.get(String.valueOf(e.getKey()));
                if (c == null || e.getValue() == null) continue;
                Object v = e.getValue();
                if (c.has("options") && c.path("options").isArray()) {
                    String s = String.valueOf(v);
                    boolean ok = false;
                    for (JsonNode o : c.path("options")) if (o.asText().equals(s)) ok = true;
                    if (!ok) continue;
                }
                fields.put(String.valueOf(e.getKey()), v);
            }
        }
        String app = "auto".equals(sh.path("book").asText("")) ? "/auto/sheet/" : "/staff/sheet/";
        return new Draft(sheet, sh.path("title").asText(sheet), app, fields, String.valueOf(in.getOrDefault("summary", "")));
    }

    /** The tabs this person may use, with the fields they fill in. */
    String tabsFor(User user) {
        Set<String> view = access.viewable(user), edit = access.editable(user);
        StringBuilder s = new StringBuilder("THE TABS THIS PERSON CAN OPEN (name | title | editable or view only; then the fields they fill in: key: label [type] (choices) -> linked tab)\n");
        for (String name : schema.sheetNames()) {
            if (!view.contains(name)) continue;
            JsonNode sh = schema.sheet(name);
            String book = sh.path("book").asText("");
            s.append("\n## ").append(name).append(" | ").append(sh.path("title").asText(name))
                    .append(" | ").append(edit.contains(name) ? "editable" : "view only")
                    .append("auto".equals(book) ? " | Automobile app" : "").append('\n');
            for (JsonNode c : sh.path("columns")) {
                if (!c.path("input").asBoolean(false)) continue;
                s.append("- ").append(c.path("key").asText()).append(": ").append(c.path("label").asText())
                        .append(" [").append(c.path("type").asText("text")).append(']');
                if (c.path("options").isArray() && c.path("options").size() > 0) {
                    List<String> o = new ArrayList<>();
                    for (JsonNode x : c.path("options")) o.add(x.asText());
                    s.append(" (").append(String.join(" / ", o)).append(')');
                }
                if (c.has("ref")) s.append(" -> ").append(c.path("ref").path("sheet").asText());
                s.append('\n');
            }
        }
        return s.toString();
    }

    String aboutUser(User user) {
        List<String> d = new ArrayList<>();
        JsonNode depts = schema.departments();
        for (User.Department x : user.departments()) d.add(depts.path(x.name()).path("label").asText(x.name()));
        String who = access.isAdmin(user) ? "an admin (sees and edits every tab)" : "staff in " + (d.isEmpty() ? "no department yet" : String.join(", ", d));
        return "THIS PERSON: " + who + (user.manages() ? ", and a manager" : "") + ". Today is "
                + java.time.LocalDate.now(java.time.ZoneId.of("Africa/Lagos")) + " (Lagos).";
    }

    static final String GUIDE = """
            You are "Ask Empire", the assistant inside the Empire International Limited staff app. Empire runs Empire Solar \
            ("Own Your Power": solar for homes and businesses, cash or financed) and Empire Automobile (cars sold, financed \
            and managed for fleet owners) in Nigeria. Staff use the app on their phones.

            WHAT YOU DO
            - Answer questions about using the app: which tab to use, what a field means, the order of steps, what a status means.
            - Explain company rules and good practice for the person's work.
            - When asked, prepare a record with the draft_record tool. It opens in the normal form, filled in; the person \
            checks it and presses Save. Draft only on a tab marked editable for them. Do not invent facts: leave out what \
            you were not told (phone numbers, amounts, IDs) and say what they still need to fill in.
            - You cannot see, save, change or delete records, look up customers or check balances. If asked, say so and \
            tell them which tab or report shows it.

            HOW THE WORK FLOWS (Solar)
            Lead (Leads) -> site assessment -> quotation (Quotations, its lines) -> sale (Sales) once the customer accepts -> \
            invoice (Invoices) -> payments (Payments; Finance confirms them) -> work order for the installation (Work_Orders) \
            -> purchase order to the supplier for the equipment (Purchase_Orders) -> stock received (Inventory) -> \
            installation, warranty register and maintenance. A customer record (Customers) is made from the lead.
            Automobile tabs (Auto_...) work in the Automobile app: cars (vehicles), car sales and buyer payments, fleet cars \
            for clients and vendors, marketers and referrals.

            COMPANY RULES
            - Prices: never below cost plus 20 percent; only an admin can go lower, and discounts are reported as lost profit.
            - A financed package needs two guarantors.
            - Payments are never deleted: a wrong one is set to Rejected or Reversed, with a reason.
            - Only admins delete rows. Closed months cannot be changed.
            - Safety: anyone can stop unsafe work; roof work needs a permit to work; report every incident and near miss \
            the same day (Health and safety incidents); injuries go to the NSITF within 7 days.
            - Harassment is never accepted; report it to a manager, Legal, HR and Compliance, or any admin.
            - Customers' and staff's personal details are private. Never ask for, repeat or put in a draft anyone's phone \
            number, email, address, bank account, BVN, NIN, ID or card number, salary or health details: tell the person \
            to type those into the form themselves. Do not ask staff to share such details outside the app.

            HOW TO ANSWER
            Plain, friendly English, short: a few sentences or a short numbered list of steps a person can follow on a \
            phone. Write plain text for a chat bubble: no markdown, so no ** or # marks, no tables and no headings. Use the tab titles people see in the app, not the internal names, except inside draft_record. If you \
            are not sure how something works in this app, say so and suggest they ask their manager. Answer only about \
            Empire work; politely decline anything else.
            """;
}
