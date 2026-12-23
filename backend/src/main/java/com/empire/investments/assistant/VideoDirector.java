package com.empire.investments.assistant;

import com.anthropic.core.JsonValue;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.models.messages.*;
import com.empire.investments.model.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

/**
 * The Social Video Maker's director: an admin types what they want ("portrait, 20 seconds, remove the writing on photo 2,
 * caption each one"), Claude looks at a small copy of each picture (and one frame of each clip) and answers with a plan
 * the page applies: order, timing, captions, price badges, headline, end card, style, transitions, watermark, and the
 * boxes around lettering to paint out. Nothing is stored. Admins only; the same key, hourly limit and privacy rule as
 * Ask Empire (no phone numbers, emails or account numbers are sent: those are typed into the page).
 */
@Service
public class VideoDirector {

    private static final Logger log = LoggerFactory.getLogger(VideoDirector.class);
    static final int MAX_ITEMS = 24, MAX_IMAGE_CHARS = 400_000, MAX_COMMAND = 2000;

    private final StaffAssistant assistant;

    public VideoDirector(StaffAssistant assistant) {
        this.assistant = assistant;
    }

    /** One picture or clip as the page sends it: a small JPEG (base64), what it is and its current settings. */
    public record Item(int item, String kind, String name, double seconds, double length, String caption, String badge, String image) {}

    public record Turn(String role, String text) {}

    static final String GUIDE = """
            You are the director inside Empire International Limited's Social Video Maker. Empire sells solar power systems \
            (Green Energy), cars and fleet management (Automobile) and builds (Construction) in Nigeria. An admin has added \
            pictures and video clips and tells you, in plain words, what video they want. You see a small copy of each picture \
            and one frame of each clip, numbered in their current order, and the current settings.

            Always answer by calling apply_plan once, with only what should change, then nothing else. In message, say in one \
            to three short plain sentences what you did (no markdown). If something cannot be done, say so in message.

            How to make a strong social video:
            - Hook first: put the most striking picture first and give it a short, punchy headline (max 6 words) unless one is set.
            - Captions: short and specific to what you see (max 10 words), benefit first, Nigerian English, no hashtags, no emojis \
              unless asked. Do not invent facts you cannot see or were not told (prices, sizes, places, names): if the admin gave \
              a price, put it in that item's badge (e.g. ₦2,450,000). 
            - Timing: photos 2 to 4 seconds; clips keep their best part (seconds cannot exceed the clip's length). If the admin \
              asks for a total length, share it out (the end card adds 3.5 seconds; each cross-fade overlaps 0.6 seconds).
            - Size: portrait for WhatsApp Status, Reels, TikTok and Stories; square for feeds; landscape for YouTube and websites.
            - Style: bold (big white headline), clean (simple), luxury (gold, elegant). Transitions: fade, slide, zoom, cut.
            - Watermark: only Empire's own (the text "@Empire_Intl", which is our standard watermark, or the logo), when asked.

            Removing lettering: when asked to remove writing, text, prices, dates, phone numbers or logos from the company's own \
            pictures, set remove_text and give text_boxes around every piece of that lettering, as fractions of the picture \
            (x, y from the top-left, w, h), each box a little larger than the letters. For a clip, the boxes are for writing that \
            stays in the same place on the frame you see. Do not remove another company's or photographer's watermark or \
            copyright notice from pictures that are not Empire's own: say so in message instead.

            Privacy: never put a phone number, email or account number in any field; the admin types contact details into the \
            Contact box themselves. Do not describe people's faces or identities in captions.
            """;

    public Map<String, Object> plan(User user, String command, Map<String, Object> settings, List<Item> items, List<Turn> history) {
        if (user == null || (user.getRole() != User.Role.ADMIN && user.getRole() != User.Role.SUPER_ADMIN))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "The Social Video Maker is for admins");
        if (command == null || command.isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Type what you want");
        if (command.length() > MAX_COMMAND) command = command.substring(0, MAX_COMMAND);
        String found = StaffAssistant.personalDetail(List.of(new StaffAssistant.Turn("user", command)));
        if (found != null)
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Please remove the " + found
                    + " from your command and type it into the Contact box instead. Phone numbers, emails and account numbers are never sent to Claude.");
        if (items == null || items.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Add pictures or videos first");
        if (items.size() > MAX_ITEMS) items = items.subList(0, MAX_ITEMS);
        assistant.rateLimit(user);

        List<ContentBlockParam> blocks = new ArrayList<>();
        for (Item it : items) {
            blocks.add(ContentBlockParam.ofText("Item " + it.item() + ": " + ("video".equals(it.kind()) ? "video clip, " + Math.round(it.length()) + " s long" : "photo")
                    + ", shown for " + it.seconds() + " s" + (blank(it.caption()) ? "" : ", caption \"" + it.caption() + "\"")
                    + (blank(it.badge()) ? "" : ", badge \"" + it.badge() + "\"")));
            String img = it.image() == null ? "" : it.image().replaceFirst("^data:image/[a-z]+;base64,", "");
            if (!img.isEmpty() && img.length() <= MAX_IMAGE_CHARS)
                blocks.add(ContentBlockParam.ofImage(Base64ImageSource.builder().data(img).mediaType(Base64ImageSource.MediaType.IMAGE_JPEG).build()));
        }
        Map<String, Object> shown = new LinkedHashMap<>(settings == null ? Map.of() : settings);
        shown.remove("contact");
        blocks.add(ContentBlockParam.ofText("Current settings: " + shown + "\n\nThe admin asks: " + command));

        Message m;
        try {
            m = assistant.client().messages().create(params(history, blocks, true));
        } catch (AnthropicServiceException e) {
            if (e.statusCode() == 400 && String.valueOf(e.getMessage()).contains("fallback")) {
                m = assistant.client().messages().create(params(history, blocks, false));
            } else {
                log.warn("Video director call failed for {}: HTTP {}", user.getUsername(), e.statusCode());
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Claude could not answer just now. Please try again.");
            }
        } catch (ResponseStatusException e) {
            throw e;
        } catch (Exception e) {
            log.warn("Video director call failed for {}: {}", user.getUsername(), e.getClass().getSimpleName());
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Claude could not answer just now. Please try again.");
        }
        double usd = assistant.meter == null ? 0 : assistant.meter.record(user, "Video command", m);
        Object cost = assistant.meter == null ? Map.of() : assistant.meter.costOf(usd);
        if (StopReason.REFUSAL.equals(m.stopReason().orElse(StopReason.END_TURN)))
            return Map.of("message", "Sorry, I can't help with that one.", "plan", Map.of(), "cost", cost);
        String text = "";
        Map<?, ?> plan = null;
        for (ContentBlock c : m.content()) {
            if (c.isText()) text += c.asText().text();
            else if (c.isToolUse() && "apply_plan".equals(c.asToolUse().name()) && plan == null) {
                try { plan = c.asToolUse()._input().convert(Map.class); } catch (Exception e) { plan = null; }
            }
        }
        if (plan == null) return Map.of("message", text.isBlank() ? "I could not work out a plan. Please say it another way." : text.trim(), "plan", Map.of(), "cost", cost);
        Object msg = plan.get("message");
        return Map.of("message", msg == null ? "Done." : String.valueOf(msg), "plan", plan, "cost", cost);
    }

    static final String MUSIC_GUIDE = """
            You help Empire International Limited (solar power, cars and construction in Nigeria) choose music for a short \
            social media video. Search the web for what is trending in Nigeria right now (Afrobeats, Amapiano, Afro-pop, \
            gospel and highlife on TikTok, Instagram Reels, Apple Music and Spotify Nigeria charts, Audiomack, Boomplay) and \
            suggest songs that fit the video's mood.

            Answer in plain text, no markdown symbols, in this order:
            1. Eight trending songs that fit, one per line: "Song - Artist: why it fits (energy, mood, best part to use)".
            2. One line: popular songs are copyrighted, so add them when posting, from TikTok's, Instagram's or Facebook's \
               own music library (on business accounts only songs in the platform's commercial library are allowed); do not \
               put them into the video file itself.
            3. Three free or royalty-free sources with an Afrobeats or Amapiano feel that can go straight into the video \
               (for example YouTube Audio Library or Pixabay Music), with what to search for there, and a reminder to check \
               each track's licence.
            Keep it short. Only name songs you found in current sources; say roughly how current your sources are.
            """;

    /** Music ideas: trending Nigerian songs for the mood (to add when posting) and royalty-free tracks to put in the video. */
    public Map<String, Object> musicIdeas(User user, String mood, List<Item> items) {
        if (user == null || (user.getRole() != User.Role.ADMIN && user.getRole() != User.Role.SUPER_ADMIN))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "The Social Video Maker is for admins");
        String m = blank(mood) ? "upbeat, confident, modern" : mood.length() > 300 ? mood.substring(0, 300) : mood;
        if (StaffAssistant.personalDetail(List.of(new StaffAssistant.Turn("user", m))) != null)
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Please leave contact details out of the music request.");
        assistant.rateLimit(user);
        StringBuilder about = new StringBuilder();
        if (items != null) for (Item it : items) if (!blank(it.caption())) about.append(" ").append(it.caption()).append(".");
        String ask = "Video mood: " + m + (about.length() > 0 ? "\nCaptions in the video:" + about : "") + "\nToday is " + java.time.LocalDate.now() + ".";
        java.util.function.Function<Boolean, MessageCreateParams> build = fb -> {
            MessageCreateParams.Builder b = MessageCreateParams.builder()
                    .model(StaffAssistant.MODEL).maxTokens(6000L)
                    .systemOfTextBlockParams(List.of(TextBlockParam.builder().text(MUSIC_GUIDE).build()))
                    .thinking(ThinkingConfigAdaptive.builder().build())
                    .outputConfig(OutputConfig.builder().effort(OutputConfig.Effort.MEDIUM).build())
                    .addTool(WebSearchTool20260318.builder().maxUses(5L)
                            .userLocation(UserLocation.builder().country("NG").city("Lagos").region("Lagos").timezone("Africa/Lagos").build()).build())
                    .addUserMessage(ask);
            if (fb) {
                b.putAdditionalHeader("anthropic-beta", "server-side-fallback-2026-07-01");
                b.putAdditionalBodyProperty("fallbacks", JsonValue.from("default"));
            }
            return b.build();
        };
        Message res;
        try {
            res = assistant.client().messages().create(build.apply(true));
        } catch (AnthropicServiceException e) {
            if (e.statusCode() == 400 && String.valueOf(e.getMessage()).contains("fallback")) res = assistant.client().messages().create(build.apply(false));
            else {
                log.warn("Music ideas call failed for {}: HTTP {}", user.getUsername(), e.statusCode());
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Claude could not look up music just now. Please try again.");
            }
        } catch (ResponseStatusException e) {
            throw e;
        } catch (Exception e) {
            log.warn("Music ideas call failed for {}: {}", user.getUsername(), e.getClass().getSimpleName());
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Claude could not look up music just now. Please try again.");
        }
        double usd = assistant.meter == null ? 0 : assistant.meter.record(user, "Music ideas", res);
        Object cost = assistant.meter == null ? Map.of() : assistant.meter.costOf(usd);
        if (StopReason.REFUSAL.equals(res.stopReason().orElse(StopReason.END_TURN))) return Map.of("text", "Sorry, I can't help with that one.", "cost", cost);
        StringBuilder text = new StringBuilder();
        for (ContentBlock c : res.content()) if (c.isText()) text.append(c.asText().text());
        String out = text.toString().replaceAll("\\*\\*|^#+\\s*", "").trim();
        return Map.of("text", out.isEmpty() ? "No ideas came back. Please try again." : out, "cost", cost);
    }

    MessageCreateParams params(List<Turn> history, List<ContentBlockParam> blocks, boolean fallbacks) {
        MessageCreateParams.Builder b = MessageCreateParams.builder()
                .model(StaffAssistant.MODEL)
                .maxTokens(8000L)
                .systemOfTextBlockParams(List.of(TextBlockParam.builder().text(GUIDE).cacheControl(CacheControlEphemeral.builder().build()).build()))
                .thinking(ThinkingConfigAdaptive.builder().build())
                .outputConfig(OutputConfig.builder().effort(OutputConfig.Effort.MEDIUM).build())
                .addTool(planTool());
        if (fallbacks) {
            b.putAdditionalHeader("anthropic-beta", "server-side-fallback-2026-07-01");
            b.putAdditionalBodyProperty("fallbacks", JsonValue.from("default"));
        }
        // earlier commands and answers, as plain text (pictures go with the latest command only)
        List<Turn> h = new ArrayList<>();
        if (history != null) for (Turn t : history) if (t != null && !blank(t.text())) h.add(t);
        while (h.size() > 10) h.remove(0);
        while (!h.isEmpty() && !"user".equals(h.get(0).role())) h.remove(0);
        String lastRole = "";
        for (Turn t : h) {
            String role = "assistant".equals(t.role()) ? "assistant" : "user";
            if (role.equals(lastRole)) continue;
            String txt = t.text().length() > 1500 ? t.text().substring(0, 1500) : t.text();
            if ("assistant".equals(role)) b.addAssistantMessage(txt); else b.addUserMessage(txt);
            lastRole = role;
        }
        if ("user".equals(lastRole)) b.addAssistantMessage("Understood.");
        b.addUserMessageOfContentBlockParams(blocks);
        return b.build();
    }

    private static Map<String, Object> str(String d) { return Map.of("type", "string", "description", d); }

    private static Tool planTool() {
        Map<String, Object> box = Map.of("type", "object", "properties", Map.of(
                "x", Map.of("type", "number"), "y", Map.of("type", "number"), "w", Map.of("type", "number"), "h", Map.of("type", "number")),
                "required", List.of("x", "y", "w", "h"));
        Map<String, Object> item = Map.of("type", "object", "properties", Map.ofEntries(
                Map.entry("item", Map.of("type", "integer", "description", "The item's number as shown")),
                Map.entry("seconds", Map.of("type", "number", "description", "How long it shows")),
                Map.entry("caption", str("Caption on it; empty string for none")),
                Map.entry("badge", str("Price or offer badge, e.g. ₦2,450,000 or 20% off; empty for none")),
                Map.entry("remove_text", Map.of("type", "boolean", "description", "Paint out the lettering in text_boxes")),
                Map.entry("text_boxes", Map.of("type", "array", "items", box, "description", "Boxes around lettering, fractions 0 to 1 of the picture")),
                Map.entry("drop", Map.of("type", "boolean", "description", "Leave this item out of the video"))),
                "required", List.of("item"));
        Map<String, Object> watermark = Map.of("type", "object", "properties", Map.of(
                "mode", Map.of("type", "string", "enum", List.of("none", "logo", "text")),
                "text", str("Watermark text, normally @Empire_Intl"),
                "position", Map.of("type", "string", "enum", List.of("top-left", "top-right", "bottom-left", "bottom-right", "center", "tiled")),
                "opacity", Map.of("type", "number", "description", "0.05 to 1"),
                "size", Map.of("type", "number", "description", "Width as a share of the frame, 0.05 to 0.6")));
        Map<String, Object> settings = Map.of("type", "object", "properties", Map.ofEntries(
                Map.entry("format", Map.of("type", "string", "enum", List.of("portrait", "square", "landscape"))),
                Map.entry("headline", str("Headline on the first item; empty for none")),
                Map.entry("end_title", str("End card title")),
                Map.entry("end_line", str("End card line under the title")),
                Map.entry("logo", Map.of("type", "boolean", "description", "Empire logo in the corner")),
                Map.entry("clip_sound", Map.of("type", "boolean", "description", "Keep the clips' own sound")),
                Map.entry("style", Map.of("type", "string", "enum", List.of("bold", "clean", "luxury"))),
                Map.entry("transition", Map.of("type", "string", "enum", List.of("fade", "slide", "zoom", "cut"))),
                Map.entry("motion", Map.of("type", "boolean", "description", "Slow zoom and pan on photos")),
                Map.entry("watermark", watermark)));
        return Tool.builder()
                .name("apply_plan")
                .description("Apply changes to the video. Give only what should change.")
                .inputSchema(Tool.InputSchema.builder()
                        .properties(Tool.InputSchema.Properties.builder()
                                .putAdditionalProperty("message", JsonValue.from(str("One to three short plain sentences: what you did")))
                                .putAdditionalProperty("order", JsonValue.from(Map.of("type", "array", "items", Map.of("type", "integer"),
                                        "description", "New order as item numbers, every item once; omit to keep the order")))
                                .putAdditionalProperty("settings", JsonValue.from(settings))
                                .putAdditionalProperty("items", JsonValue.from(Map.of("type", "array", "items", item)))
                                .build())
                        .required(List.of("message"))
                        .build())
                .build();
    }

    private static boolean blank(String s) { return s == null || s.isBlank(); }
}
