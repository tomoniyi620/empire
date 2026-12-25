package com.empire.investments.notify;

import com.empire.investments.model.User;
import com.empire.investments.repository.UserRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * "The ball is in your court": records a notice for each login concerned (the bell in the app, and the number on the
 * app icon) and sends it to every phone or computer where they turned notifications on. A notice never stops the work
 * that caused it: any failure here is logged and ignored.
 */
@Service
public class Notifier {
    private static final Logger log = LoggerFactory.getLogger(Notifier.class);
    static final ZoneId LAGOS = ZoneId.of("Africa/Lagos");
    /** Contact the push services see in the VAPID token (the website, not a person's email). */
    static final String SUBJECT = "https://www.empireinvestmentsintl.com";

    private final NoticeRepository notices;
    private final PushSubscriptionRepository subs;
    private final VapidKeyRepository keys;
    private final UserRepository users;
    private final ObjectMapper mapper;
    private final ExecutorService sender = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "web-push");
        t.setDaemon(true);
        return t;
    });
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private volatile VapidKey vapid;

    public Notifier(NoticeRepository notices, PushSubscriptionRepository subs, VapidKeyRepository keys, UserRepository users, ObjectMapper mapper) {
        this.notices = notices;
        this.subs = subs;
        this.keys = keys;
        this.users = users;
        this.mapper = mapper;
    }

    // ------------------------------------------------------------------ who gets it

    /** Active staff in any of these departments, and (if admins) the admins. Never the person who caused it. */
    public Set<String> staffOf(Collection<User.Department> departments, boolean admins) {
        Set<String> out = new LinkedHashSet<>();
        for (User u : users.findAll()) {
            if (!u.isActive()) continue;
            boolean admin = u.getRole() == User.Role.ADMIN || u.getRole() == User.Role.SUPER_ADMIN;
            if ((admins && admin) || (u.getRole() == User.Role.STAFF && departments.stream().anyMatch(u::hasDepartment)))
                out.add(u.getUsername());
        }
        return out;
    }

    /** Active super admins. */
    public Set<String> superAdmins() {
        Set<String> out = new LinkedHashSet<>();
        for (User u : users.findAll()) if (u.isActive() && u.getRole() == User.Role.SUPER_ADMIN) out.add(u.getUsername());
        return out;
    }

    /** Who approves payments, reversals and power-on overrides: admins, Finance staff and managers. */
    public Set<String> approvers() {
        Set<String> out = staffOf(List.of(User.Department.FINANCE), true);
        for (User u : users.findAll()) if (u.isActive() && u.manages()) out.add(u.getUsername());
        return out;
    }

    /** Every active portal login that has this role. */
    public Set<String> portalUsers(User.Role role) {
        Set<String> out = new LinkedHashSet<>();
        for (User u : users.findAll())
            if (u.isActive() && u.getMergedInto() == null && u.portalRoles().contains(role))
                out.add(u.getUsername());
        return out;
    }

    /** The portal logins of a person in a role (by their name in that role's tab). */
    public Set<String> portalOf(User.Role role, String partyName) {
        Set<String> out = new LinkedHashSet<>();
        if (partyName == null || partyName.isBlank()) return out;
        for (User u : users.findAll())
            if (u.isActive() && u.getMergedInto() == null && u.portalRoles().contains(role)
                    && u.hasNameFor(role, partyName))
                out.add(u.getUsername());
        return out;
    }

    // ------------------------------------------------------------------ sending

    /** Notify these logins, except the one who caused it (may be null). */
    public void send(Collection<String> usernames, String except, String title, String body, String url) {
        try {
            Set<String> to = new LinkedHashSet<>(usernames);
            if (except != null) to.remove(except);
            if (to.isEmpty()) return;
            LocalDateTime now = LocalDateTime.now(LAGOS);
            List<Runnable> pushes = new ArrayList<>();
            for (String u : to) {
                Notice n = new Notice();
                n.setUsername(u);
                n.setTitle(cut(title, 150));
                n.setBody(cut(body, 500));
                n.setUrl(cut(url, 300));
                n.setCreatedAt(now);
                notices.save(n);
                long unread = notices.countByUsernameAndReadAtIsNull(u);
                Map<String, Object> payload = new LinkedHashMap<>();
                payload.put("title", n.getTitle());
                payload.put("body", n.getBody() == null ? "" : n.getBody());
                payload.put("url", n.getUrl() == null ? "/" : n.getUrl());
                payload.put("badge", unread);
                payload.put("tag", "empire-" + n.getId());
                byte[] json = mapper.writeValueAsBytes(payload);
                for (PushSubscription s : subs.findByUsername(u)) {
                    long id = s.getId();
                    String endpoint = s.getEndpoint(), p256dh = s.getP256dh(), auth = s.getAuth();
                    pushes.add(() -> push(id, endpoint, p256dh, auth, json));
                }
            }
            // send once the change that caused the notice is saved
            Runnable go = () -> pushes.forEach(sender::submit);
            if (TransactionSynchronizationManager.isSynchronizationActive())
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override public void afterCommit() { go.run(); }
                });
            else go.run();
        } catch (Exception e) {
            log.warn("Could not record a notification: {}", e.toString());
        }
    }

    /** Sends one encrypted push. Returns the push service's HTTP status (or -1). */
    int push(long subId, String endpoint, String p256dh, String auth, byte[] json) {
        try {
            VapidKey k = vapid();
            byte[] body = WebPush.encrypt(json, WebPush.B64URL_DEC.decode(p256dh), WebPush.B64URL_DEC.decode(auth));
            HttpRequest req = HttpRequest.newBuilder(URI.create(endpoint))
                    .timeout(Duration.ofSeconds(20))
                    .header("TTL", "86400")
                    .header("Urgency", "high")
                    .header("Content-Encoding", "aes128gcm")
                    .header("Content-Type", "application/octet-stream")
                    .header("Authorization", WebPush.vapidAuthorization(endpoint, SUBJECT,
                            WebPush.B64URL_DEC.decode(k.getPublicKey()),
                            WebPush.privateKey(Base64.getDecoder().decode(k.getPrivateKey())),
                            System.currentTimeMillis() / 1000))
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                    .build();
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            int code = res.statusCode();
            if (code == 404 || code == 410) {
                subs.deleteById(subId);   // the phone turned notifications off or the app was removed
            } else if (code >= 200 && code < 300) {
                subs.findById(subId).ifPresent(s -> { s.setLastSentAt(LocalDateTime.now(LAGOS)); subs.save(s); });
            } else {
                log.warn("Push service answered {} for subscription {}: {}", code, subId, cut(res.body(), 200));
            }
            return code;
        } catch (Exception e) {
            log.warn("Could not send a push to subscription {}: {}", subId, e.toString());
            return -1;
        }
    }

    // ------------------------------------------------------------------ keys and subscriptions

    /** The server's VAPID key pair, made on first use. */
    synchronized VapidKey vapid() {
        if (vapid != null) return vapid;
        vapid = keys.findFirstByOrderByIdAsc().orElseGet(() -> {
            KeyPair kp = WebPush.newKeyPair();
            VapidKey k = new VapidKey();
            k.setPublicKey(WebPush.B64URL.encodeToString(WebPush.raw((ECPublicKey) kp.getPublic())));
            k.setPrivateKey(Base64.getEncoder().encodeToString(((ECPrivateKey) kp.getPrivate()).getEncoded()));
            k.setCreatedAt(LocalDateTime.now(LAGOS));
            return keys.save(k);
        });
        return vapid;
    }

    public String publicKey() {
        return vapid().getPublicKey();
    }

    @Transactional
    public void subscribe(String username, String endpoint, String p256dh, String auth, String userAgent) {
        if (endpoint == null || !endpoint.startsWith("https://") || endpoint.length() > 700)
            throw new IllegalArgumentException("Not a push address");
        // check the keys are usable before saving
        WebPush.publicKey(WebPush.B64URL_DEC.decode(p256dh));
        if (WebPush.B64URL_DEC.decode(auth).length < 16) throw new IllegalArgumentException("Bad auth secret");
        PushSubscription s = subs.findByEndpoint(endpoint).orElseGet(PushSubscription::new);
        s.setUsername(username);     // a shared phone: the last login to turn notifications on gets them
        s.setEndpoint(endpoint);
        s.setP256dh(p256dh);
        s.setAuth(auth);
        s.setUserAgent(cut(userAgent, 200));
        if (s.getCreatedAt() == null) s.setCreatedAt(LocalDateTime.now(LAGOS));
        subs.save(s);
    }

    @Transactional
    public void unsubscribe(String username, String endpoint) {
        subs.findByEndpoint(endpoint).filter(s -> s.getUsername().equals(username)).ifPresent(subs::delete);
    }

    public int devices(String username) {
        return subs.findByUsername(username).size();
    }

    /** Old notices go after 90 days. */
    @Scheduled(cron = "0 30 3 * * *", zone = "Africa/Lagos")
    @Transactional
    public void tidy() {
        notices.deleteOlderThan(LocalDateTime.now(LAGOS).minusDays(90));
    }

    static String cut(String s, int max) {
        if (s == null) return null;
        return s.length() > max ? s.substring(0, max - 1) + "…" : s;
    }
}
