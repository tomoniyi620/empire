package com.empire.investments.service;

import com.empire.investments.assistant.LabelReadRepository;
import com.empire.investments.marketing.MarketingMaterialRepository;
import com.empire.investments.marketing.MarketingService;
import com.empire.investments.model.MediaFile;
import com.empire.investments.model.User;
import com.empire.investments.paydocs.PaymentDocRepository;
import com.empire.investments.portal.PortalDocumentRepository;
import com.empire.investments.portal.PrivateStorage;
import com.empire.investments.recorddocs.RecordDocRepository;
import com.empire.investments.repository.MediaFileRepository;
import com.empire.investments.repository.SiteContentRepository;
import com.empire.investments.sitephotos.SitePhotoRepository;
import com.empire.investments.talk.TalkClipRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.function.Consumer;

/**
 * Everything a login uploaded, for when a super admin deletes the login (owner, 2026-12-28): website pictures, files
 * attached to records, payment documents, portal documents, site photos, label photos, marketing materials and voice
 * clips. A website picture still in use on the website is kept, so the site does not lose it.
 */
@Service
public class UserUploads {

    private static final Logger log = LoggerFactory.getLogger(UserUploads.class);

    private final MediaFileRepository media;
    private final R2StorageService r2;
    private final SiteContentRepository content;
    private final RecordDocRepository recordDocs;
    private final PaymentDocRepository paymentDocs;
    private final PortalDocumentRepository portalDocs;
    private final SitePhotoRepository sitePhotos;
    private final LabelReadRepository labelReads;
    private final MarketingMaterialRepository marketing;
    private final MarketingService marketingService;
    private final TalkClipRepository clips;
    private final PrivateStorage storage;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;

    public UserUploads(MediaFileRepository media, R2StorageService r2, SiteContentRepository content, RecordDocRepository recordDocs,
                       PaymentDocRepository paymentDocs, PortalDocumentRepository portalDocs, SitePhotoRepository sitePhotos,
                       LabelReadRepository labelReads, MarketingMaterialRepository marketing, MarketingService marketingService,
                       TalkClipRepository clips, PrivateStorage storage, org.springframework.jdbc.core.JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.media = media;
        this.r2 = r2;
        this.content = content;
        this.recordDocs = recordDocs;
        this.paymentDocs = paymentDocs;
        this.portalDocs = portalDocs;
        this.sitePhotos = sitePhotos;
        this.labelReads = labelReads;
        this.marketing = marketing;
        this.marketingService = marketingService;
        this.clips = clips;
        this.storage = storage;
    }

    private static boolean same(String a, String b) { return a != null && b != null && a.trim().equalsIgnoreCase(b.trim()); }

    /** Website pictures in use: any site setting that names the file. */
    private boolean inUse(MediaFile m) {
        String url = m.getPublicUrl(), file = m.getFilename();
        return content.findAll().stream().map(c -> c.getValue() == null ? "" : c.getValue())
                .anyMatch(v -> (url != null && !url.isBlank() && v.contains(url)) || (file != null && !file.isBlank() && v.contains(file)));
    }

    /** How many of each kind the login uploaded (website pictures in use not counted). */
    public Map<String, Integer> count(User u) {
        String n = u.getUsername();
        Map<String, Integer> out = new LinkedHashMap<>();
        put(out, "Website pictures", (int) media.findByUploadedByOrderByCreatedAtDesc(u).stream().filter(m -> !inUse(m)).count());
        put(out, "Files on records", (int) recordDocs.findAll().stream().filter(d -> same(d.getUploadedBy(), n)).count());
        put(out, "Payment documents", (int) paymentDocs.findAll().stream().filter(d -> same(d.getUploadedBy(), n)).count());
        put(out, "Portal documents", (int) portalDocs.findAll().stream().filter(d -> same(d.getOwnerUsername(), n)).count());
        put(out, "Site photos", (int) sitePhotos.findAll().stream().filter(p -> same(p.getUsername(), n)).count());
        put(out, "Label photos", (int) labelReads.findAll().stream().filter(r -> same(r.getUsername(), n)).count());
        put(out, "Marketing materials", (int) marketing.findAll().stream().filter(m -> same(m.getCreatedBy(), n)).count());
        put(out, "Voice clips", (int) clips.findAll().stream().filter(c -> same(c.getFromUser(), n)).count());
        return out;
    }

    private static void put(Map<String, Integer> m, String k, int v) { if (v > 0) m.put(k, v); }

    /** Deletes them (records and stored files). Returns how many went, by kind, and how many website pictures were kept. */
    public Map<String, Integer> delete(User u) {
        String n = u.getUsername();
        Map<String, Integer> out = new LinkedHashMap<>();
        int kept = 0, gone = 0;
        for (MediaFile m : media.findByUploadedByOrderByCreatedAtDesc(u)) {
            if (inUse(m)) {          // still on the website: kept, no longer linked to the login
                m.setUploadedBy(null);
                media.save(m);
                kept++;
                continue;
            }
            try { r2.delete(m.getFilePath()); } catch (Exception e) { log.warn("Website picture {}: {}", m.getFilename(), e.toString()); }
            media.delete(m);
            gone++;
        }
        put(out, "Website pictures", gone);
        if (kept > 0) out.put("Website pictures kept (in use on the website)", kept);
        put(out, "Files on records", each(recordDocs.findAll().stream().filter(d -> same(d.getUploadedBy(), n)).toList(),
                d -> { file(d.getStorageKey()); recordDocs.delete(d); }));
        put(out, "Payment documents", each(paymentDocs.findAll().stream().filter(d -> same(d.getUploadedBy(), n)).toList(),
                d -> { file(d.getStorageKey()); paymentDocs.delete(d); }));
        put(out, "Portal documents", each(portalDocs.findAll().stream().filter(d -> same(d.getOwnerUsername(), n)).toList(),
                d -> { file(d.getStorageKey()); portalDocs.delete(d); }));
        put(out, "Site photos", each(sitePhotos.findAll().stream().filter(p -> same(p.getUsername(), n)).toList(),
                p -> { file(p.getStorageKey()); sitePhotos.delete(p); }));
        put(out, "Label photos", each(labelReads.findAll().stream().filter(r -> same(r.getUsername(), n)).toList(),
                r -> { file(r.getStorageKey()); labelReads.delete(r); }));
        put(out, "Marketing materials", each(marketing.findAll().stream().filter(m -> same(m.getCreatedBy(), n)).toList(),
                marketingService::removeOf));
        put(out, "Voice clips", each(clips.findAll().stream().filter(c -> same(c.getFromUser(), n)).toList(),
                c -> { file(c.getStorageKey()); clips.delete(c); }));
        log.info("Deleted the uploads of {}: {}", n, out);
        return out;
    }

    /** What a later login with the same username must not inherit (records kept are marked with this instead of the username). */
    public static String tombstone(User u) { return "deleted#" + u.getId(); }

    /**
     * The deleted login's username is freed: its notices, saved signature and "heard" marks are deleted; its portal forms,
     * portal chat and training and assistant records are kept for staff, marked deleted#id, so a new login that later gets the
     * same username sees none of them; it leaves every mailbox it could open.
     */
    public Map<String, Integer> release(User u) {
        String n = u.getUsername(), t = tombstone(u);
        Map<String, Integer> out = new LinkedHashMap<>();
        put(out, "Notices", sql("DELETE FROM notifications WHERE username = ?", n));
        put(out, "Saved signature", sql("DELETE FROM signatures WHERE username = ?", n));
        sql("DELETE FROM talk_heard WHERE username = ?", n);
        sql("DELETE FROM mailbox_users WHERE username = ?", n);
        sql("UPDATE portal_submissions SET owner_username = ? WHERE owner_username = ?", t, n);
        sql("UPDATE portal_messages SET thread_username = ? WHERE thread_username = ?", t, n);
        sql("UPDATE training_video_watches SET username = ? WHERE username = ?", t, n);
        sql("UPDATE claude_usage SET username = ? WHERE username = ?", t, n);
        return out;
    }

    private int sql(String q, Object... args) {
        try { return jdbc.update(q, args); }
        catch (Exception e) { log.warn("{}: {}", q, e.getMessage()); return 0; }   // a table not made yet (that feature never used)
    }

    private void file(String key) {
        if (key == null || key.isBlank()) return;
        try { storage.delete(key); } catch (Exception e) { log.warn("Stored file {}: {}", key, e.toString()); }
    }

    private static <T> int each(List<T> rows, Consumer<T> del) {
        int n = 0;
        for (T r : rows) {
            try { del.accept(r); n++; } catch (Exception e) { log.warn("Upload not deleted: {}", e.toString()); }
        }
        return n;
    }
}
