package com.empire.investments.shutdown;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Simbase API v2: sends an SMS to a box's SIM and reads the box's replies.
 * The API key lives only on the server: the simbase.api-key property (SIMBASE_API_KEY), or else the key file
 * (simbase.api-key-file, by default /root/.simbase-key), read when needed so adding the file needs no restart.
 * The key needs the scopes simcards.sms:write, simcards.sms:read and simcards.details:read.
 */
@Component
public class SimbaseClient {

    static final String DEFAULT_BASE = "https://api.simbase.com/v2";

    private final String base;

    private final String key;
    private final String keyFile;
    private final ObjectMapper mapper;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    public SimbaseClient(@Value("${simbase.api-key:${SIMBASE_API_KEY:}}") String key,
                         @Value("${simbase.api-key-file:${SIMBASE_API_KEY_FILE:/root/.simbase-key}}") String keyFile,
                         @Value("${simbase.base-url:" + DEFAULT_BASE + "}") String base,
                         ObjectMapper mapper) {
        this.base = base == null || base.isBlank() ? DEFAULT_BASE : base.replaceAll("/+$", "");
        this.key = key == null ? "" : key.trim();
        this.keyFile = keyFile;
        this.mapper = mapper;
    }

    /** A Simbase call that did not go through, with the reason staff can act on. */
    public static class SimbaseException extends Exception {
        public SimbaseException(String m) { super(m); }
    }

    public record Sms(String timestamp, String message) {}

    String apiKey() {
        if (!key.isEmpty()) return clean(key);
        try {
            Path p = Path.of(keyFile);
            if (Files.isReadable(p)) return clean(Files.readString(p, StandardCharsets.UTF_8));
        } catch (Exception ignored) { /* no key file */ }
        return "";
    }

    /** The key as pasted, without a "Bearer " in front, line breaks, spaces or invisible characters. */
    static String clean(String raw) {
        if (raw == null) return "";
        String k = raw.replace("\uFEFF", "").trim().replaceFirst("(?i)^bearer\\s+", "");
        return k.replaceAll("[^\\x21-\\x7E]", "");
    }

    public boolean configured() { return !apiKey().isEmpty(); }

    static String iccid(String v) throws SimbaseException {
        String d = v == null ? "" : v.replace(" ", "").trim();
        if (!d.matches("\\d{10,22}")) throw new SimbaseException("The SIM ICCID must be its digits only (on the SIM card or in Simbase)");
        return d;
    }

    /** Sends one SMS (160 characters at most) to the SIM. */
    public void send(String simIccid, String message) throws SimbaseException {
        String k = apiKey();
        if (k.isEmpty()) throw new SimbaseException("The Simbase API key is not set on the server yet");
        if (message == null || message.isEmpty() || message.length() > 160) throw new SimbaseException("An SMS is 1 to 160 characters");
        try {
            byte[] body = mapper.writeValueAsBytes(Map.of("message", message));
            HttpRequest req = HttpRequest.newBuilder(URI.create(base + "/simcards/" + iccid(simIccid) + "/sms"))
                    .timeout(Duration.ofSeconds(20))
                    .header("Authorization", "Bearer " + k)
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body)).build();
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (res.statusCode() / 100 != 2) throw new SimbaseException(problem(res));
        } catch (SimbaseException e) {
            throw e;
        } catch (IllegalArgumentException e) {
            throw new SimbaseException("The request to Simbase could not be made (" + e.getMessage() + "): check the key file holds only the key");
        } catch (java.net.http.HttpTimeoutException e) {
            throw new SimbaseException("Simbase did not answer in time: try again");
        } catch (java.io.IOException e) {
            throw new SimbaseException("Could not reach Simbase (" + e.getClass().getSimpleName() + "): check the server's internet connection");
        } catch (Exception e) {
            throw new SimbaseException("Could not reach Simbase: " + e.getClass().getSimpleName());
        }
    }

    /** The box's latest replies (SMS from the SIM), newest first. */
    public List<Sms> replies(String simIccid) throws SimbaseException {
        String k = apiKey();
        if (k.isEmpty()) throw new SimbaseException("The Simbase API key is not set on the server yet");
        try {
            String q = "?direction=mo&limit=" + URLEncoder.encode("20", StandardCharsets.UTF_8);
            HttpRequest req = HttpRequest.newBuilder(URI.create(base + "/simcards/" + iccid(simIccid) + "/sms" + q))
                    .timeout(Duration.ofSeconds(20))
                    .header("Authorization", "Bearer " + k)
                    .header("Accept", "application/json")
                    .GET().build();
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (res.statusCode() / 100 != 2) throw new SimbaseException(problem(res));
            List<Sms> out = new ArrayList<>();
            for (JsonNode s : mapper.readTree(res.body()).path("sms"))
                if (!"mt".equalsIgnoreCase(s.path("direction").asText()))
                    out.add(new Sms(s.path("timestamp").asText(""), s.path("message").asText("")));
            return out;
        } catch (SimbaseException e) {
            throw e;
        } catch (IllegalArgumentException e) {
            throw new SimbaseException("The request to Simbase could not be made (" + e.getMessage() + "): check the key file holds only the key");
        } catch (java.net.http.HttpTimeoutException e) {
            throw new SimbaseException("Simbase did not answer in time: try again");
        } catch (java.io.IOException e) {
            throw new SimbaseException("Could not reach Simbase (" + e.getClass().getSimpleName() + "): check the server's internet connection");
        } catch (Exception e) {
            throw new SimbaseException("Could not reach Simbase: " + e.getClass().getSimpleName());
        }
    }

    private String problem(HttpResponse<String> res) {
        String msg = "";
        try { msg = mapper.readTree(res.body()).path("message").asText(""); } catch (Exception ignored) { /* not JSON */ }
        return switch (res.statusCode()) {
            case 401 -> "Simbase refused the API key (wrong or expired)";
            case 402 -> "The Simbase balance is too low: top it up";
            case 403 -> "The Simbase API key lacks a permission (it needs SMS send and read)";
            case 404 -> "Simbase does not know this SIM (check the ICCID)";
            case 429 -> "Too many calls to Simbase: it will try again later";
            default -> "Simbase answered " + res.statusCode() + (msg.isEmpty() ? "" : ": " + msg);
        };
    }
}
