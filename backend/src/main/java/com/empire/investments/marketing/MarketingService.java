package com.empire.investments.marketing;

import com.empire.investments.model.User;
import com.empire.investments.notify.Notifier;
import com.empire.investments.repository.UserRepository;
import com.empire.investments.service.R2StorageService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.*;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Marketing materials: videos, pictures and PDFs that staff send to marketers, who download them and share them on
 * social media. Big videos are sent in pieces (chunks) so they get past the 10-15 MB upload limit of the server.
 */
@Service
public class MarketingService {

    static final long MAX_BYTES = 300L * 1024 * 1024;
    static final int MAX_CHUNK = 8 * 1024 * 1024;
    static final Set<String> AUDIENCES = Set.of("SOLAR", "AUTO", "BOTH");
    private static final Set<User.Department> MAKERS = EnumSet.of(User.Department.SALES, User.Department.AUTO_SALES, User.Department.AUTOMOBILE);

    private final MarketingMaterialRepository repo;
    private final UserRepository users;
    private final R2StorageService r2;
    @Autowired(required = false)
    private Notifier notifier;

    /** When set (the preview server), files are kept on this disk folder and served by the app, not put in public storage. */
    @Value("${empire.marketing.local-dir:}")
    private String localDir;

    private final Path tempDir = Paths.get(System.getProperty("java.io.tmpdir"), "empire-marketing");
    private final Map<String, Upload> uploads = new ConcurrentHashMap<>();
    private final SecureRandom random = new SecureRandom();

    public MarketingService(MarketingMaterialRepository repo, UserRepository users, R2StorageService r2) {
        this.repo = repo;
        this.users = users;
        this.r2 = r2;
    }

    static final class Upload {
        String owner, fileName, contentType;
        long size, received;
        int next;
        long started = System.currentTimeMillis();
        Path file;
    }

    /* ---------- who can do what ---------- */

    User user(String username) {
        return users.findByUsername(username).orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN));
    }

    /** Admins, and Sales or Automobile staff, can add and remove marketing materials. */
    static boolean canManage(User u) {
        if (u == null || !u.isActive()) return false;
        if (u.getRole() == User.Role.ADMIN || u.getRole() == User.Role.SUPER_ADMIN) return true;
        if (u.getRole() != User.Role.STAFF) return false;
        for (User.Department d : u.departments()) if (MAKERS.contains(d)) return true;
        return false;
    }

    User manager(String username) {
        User u = user(username);
        if (!canManage(u)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only admins and Sales staff can manage marketing materials");
        return u;
    }

    /** The audiences a marketer sees: solar marketers get SOLAR and BOTH, automobile marketers AUTO and BOTH. */
    static List<String> audiencesFor(User u, String business) {
        List<User.Role> roles = u.portalRoles();
        boolean auto = "AUTO".equalsIgnoreCase(business);
        User.Role need = auto ? User.Role.AUTO_MARKETER : User.Role.MARKETER;
        if (!roles.contains(need)) return List.of();
        return List.of(auto ? "AUTO" : "SOLAR", "BOTH");
    }

    /* ---------- sending a file in pieces ---------- */

    public Map<String, Object> start(String username, String fileName, long size, String contentType) throws IOException {
        manager(username);
        cleanStale();
        if (size <= 0) throw bad("The file is empty");
        if (size > MAX_BYTES) throw bad("Files must be " + (MAX_BYTES / 1048576) + " MB or smaller");
        String name = safeName(fileName);
        if (kindOf(contentType, name) == null) throw bad("Send a video (MP4, MOV or WebM), a picture (JPG, PNG, WebP or GIF) or a PDF");
        Files.createDirectories(tempDir);
        Upload up = new Upload();
        up.owner = username;
        up.fileName = name;
        up.contentType = contentType == null ? "" : contentType;
        up.size = size;
        String id = token();
        up.file = tempDir.resolve(id + ".part");
        Files.deleteIfExists(up.file);
        Files.createFile(up.file);
        uploads.put(id, up);
        return Map.of("uploadId", id, "chunkSize", MAX_CHUNK);
    }

    public Map<String, Object> chunk(String username, String id, int index, byte[] data) throws IOException {
        Upload up = mine(username, id);
        synchronized (up) {
            if (data == null || data.length == 0) throw bad("Empty piece");
            if (data.length > MAX_CHUNK) throw bad("Piece too big");
            if (index == up.next - 1) return Map.of("received", up.received); // a retry of the last piece that already arrived
            if (index != up.next) throw bad("Pieces arrived out of order: expected " + up.next + ", got " + index);
            if (up.received + data.length > up.size) throw bad("More data than the file size");
            Files.write(up.file, data, StandardOpenOption.APPEND);
            up.received += data.length;
            up.next++;
            return Map.of("received", up.received);
        }
    }

    @Transactional
    public Map<String, Object> finish(String username, String id, String title, String caption, String audience, boolean notify) throws IOException {
        Upload up = mine(username, id);
        synchronized (up) {
            if (up.received != up.size) throw bad("The file did not finish sending (" + up.received + " of " + up.size + " bytes)");
            String t = trim(title, 150);
            if (t.isEmpty()) throw bad("Give it a title");
            String aud = audience == null ? "BOTH" : audience.trim().toUpperCase(Locale.ROOT);
            if (!AUDIENCES.contains(aud)) throw bad("Audience must be SOLAR, AUTO or BOTH");
            byte[] head = new byte[16];
            int n;
            try (InputStream in = Files.newInputStream(up.file)) { n = in.readNBytes(head, 0, 16); }
            String sniffed = sniff(Arrays.copyOf(head, n));
            if (sniffed == null) throw bad("This file is not a video, picture or PDF that can be shared");
            String kind = sniffed.startsWith("video/") ? "VIDEO" : sniffed.startsWith("image/") ? "IMAGE" : "PDF";
            String ext = extFor(sniffed);
            String base = up.fileName.replaceAll("\\.[A-Za-z0-9]{1,5}$", "");
            String key = "empire/marketing/" + LocalDateTime.now().getYear() + "/" + token() + "." + ext;
            String url = store(up.file, key, sniffed);

            MarketingMaterial m = new MarketingMaterial();
            m.setTitle(t);
            m.setCaption(trim(caption, 2000));
            m.setKind(kind);
            m.setAudience(aud);
            m.setFileName(trim(base, 150) + "." + ext);
            m.setContentType(sniffed);
            m.setSizeBytes(up.size);
            m.setStorageKey(key);
            m.setUrl(url);
            m.setCreatedBy(username);
            m.setCreatedAt(LocalDateTime.now());
            repo.save(m);
            drop(id);
            int told = notify ? tellMarketers(m) : 0;
            Map<String, Object> out = new LinkedHashMap<>(view(m, true));
            out.put("notified", told);
            return out;
        }
    }

    public void cancel(String username, String id) {
        Upload up = uploads.get(id);
        if (up != null && up.owner.equals(username)) drop(id);
    }

    /* ---------- listing, removing, downloading ---------- */

    public List<Map<String, Object>> list(String username) {
        manager(username);
        List<Map<String, Object>> out = new ArrayList<>();
        for (MarketingMaterial m : repo.findAllByOrderByCreatedAtDesc()) out.add(view(m, true));
        return out;
    }

    @Transactional
    public Map<String, Object> update(String username, long id, String title, String caption, String audience) {
        manager(username);
        MarketingMaterial m = repo.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (title != null) {
            String t = trim(title, 150);
            if (t.isEmpty()) throw bad("Give it a title");
            m.setTitle(t);
        }
        if (caption != null) m.setCaption(trim(caption, 2000));
        if (audience != null) {
            String aud = audience.trim().toUpperCase(Locale.ROOT);
            if (!AUDIENCES.contains(aud)) throw bad("Audience must be SOLAR, AUTO or BOTH");
            m.setAudience(aud);
        }
        return view(repo.save(m), true);
    }

    @Transactional
    public void delete(String username, long id) {
        manager(username);
        MarketingMaterial m = repo.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        repo.delete(m);
        try {
            if (local()) Files.deleteIfExists(localPath(m.getStorageKey()));
            else r2.delete(m.getStorageKey());
        } catch (Exception ignored) {
            // the record is gone; a left-over file does no harm
        }
    }

    /** A deleted login's material (UserUploads): the record and its file, no manager check. */
    public void removeOf(MarketingMaterial m) {
        repo.delete(m);
        try {
            if (local()) Files.deleteIfExists(localPath(m.getStorageKey()));
            else r2.delete(m.getStorageKey());
        } catch (Exception ignored) {
            // the record is gone; a left-over file does no harm
        }
    }

    public List<Map<String, Object>> forMarketer(String username, String business) {
        List<String> aud = audiencesFor(user(username), business);
        if (aud.isEmpty()) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        List<Map<String, Object>> out = new ArrayList<>();
        for (MarketingMaterial m : repo.findByAudienceInOrderByCreatedAtDesc(aud)) out.add(view(m, false));
        return out;
    }

    /** The file, for a marketer (who must be allowed to see it) or a staff member who manages materials. */
    @Transactional
    public MarketingMaterial forDownload(String username, long id) {
        User u = user(username);
        MarketingMaterial m = repo.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (canManage(u)) return m;
        boolean ok = (audiencesFor(u, "SOLAR").contains(m.getAudience())) || (audiencesFor(u, "AUTO").contains(m.getAudience()));
        if (!ok) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        m.setDownloads(m.getDownloads() + 1);
        return repo.save(m);
    }

    public InputStream open(MarketingMaterial m) throws IOException {
        return local() ? Files.newInputStream(localPath(m.getStorageKey())) : r2.open(m.getStorageKey());
    }

    /** A file kept on the local disk (preview server only). */
    public Path localFile(String key) {
        if (!local()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        Path p = localPath(key);
        if (!Files.isRegularFile(p)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return p;
    }

    /* ---------- helpers ---------- */

    /** Tells the marketers it is for, and the Sales team of that business (who share it too), apart from whoever added it. */
    private int tellMarketers(MarketingMaterial m) {
        if (notifier == null) return 0;
        boolean solar = !"AUTO".equals(m.getAudience()), auto = !"SOLAR".equals(m.getAudience());
        Set<String> to = new LinkedHashSet<>();
        if (solar) to.addAll(notifier.portalUsers(User.Role.MARKETER));
        if (auto) to.addAll(notifier.portalUsers(User.Role.AUTO_MARKETER));
        String what = switch (m.getKind()) { case "VIDEO" -> "video"; case "IMAGE" -> "picture"; default -> "document"; };
        String title = "New " + what + " to share: " + m.getTitle();
        if (!to.isEmpty()) notifier.send(to, m.getCreatedBy(), title,
                "Download it from your portal and share it on WhatsApp, Facebook, Instagram or TikTok. The suggested caption is there to copy.",
                "/portal/#p-marketing-materials");
        List<User.Department> depts = new ArrayList<>();
        if (solar) depts.add(User.Department.SALES);
        if (auto) depts.add(User.Department.AUTO_SALES);
        Set<String> sales = new LinkedHashSet<>(notifier.staffOf(depts, false));
        sales.removeAll(to);
        if (!sales.isEmpty()) notifier.send(sales, m.getCreatedBy(), title,
                "Download it and share it on your social media and WhatsApp status. The suggested caption is there to copy.",
                "/staff/marketing/");
        sales.remove(m.getCreatedBy());
        Set<String> all = new LinkedHashSet<>(to);
        all.addAll(sales);
        all.remove(m.getCreatedBy());
        return all.size();
    }

    Map<String, Object> view(MarketingMaterial m, boolean staff) {
        Map<String, Object> x = new LinkedHashMap<>();
        x.put("id", m.getId());
        x.put("title", m.getTitle());
        x.put("caption", m.getCaption() == null ? "" : m.getCaption());
        x.put("kind", m.getKind());
        x.put("audience", m.getAudience());
        x.put("fileName", m.getFileName());
        x.put("contentType", m.getContentType());
        x.put("size", m.getSizeBytes());
        x.put("url", m.getUrl());
        x.put("createdAt", m.getCreatedAt() == null ? null : m.getCreatedAt().toString());
        if (staff) {
            x.put("createdBy", m.getCreatedBy());
            x.put("downloads", m.getDownloads());
        }
        return x;
    }

    private String store(Path file, String key, String contentType) throws IOException {
        if (local()) {
            Path target = localPath(key);
            Files.createDirectories(target.getParent());
            Files.copy(file, target, StandardCopyOption.REPLACE_EXISTING);
            return "/api/public/marketing/file/" + key;
        }
        return r2.upload(file, key, contentType);
    }

    private boolean local() {
        return localDir != null && !localDir.isBlank();
    }

    private Path localPath(String key) {
        Path root = Paths.get(localDir).toAbsolutePath().normalize();
        Path p = root.resolve(key).normalize();
        if (!p.startsWith(root)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return p;
    }

    private Upload mine(String username, String id) {
        Upload up = id == null ? null : uploads.get(id);
        if (up == null || !up.owner.equals(username)) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "That upload has expired: send the file again");
        return up;
    }

    private void drop(String id) {
        Upload up = uploads.remove(id);
        if (up != null) try { Files.deleteIfExists(up.file); } catch (IOException ignored) { }
    }

    private void cleanStale() {
        long cutoff = System.currentTimeMillis() - 6L * 3600 * 1000;
        for (Map.Entry<String, Upload> e : new ArrayList<>(uploads.entrySet()))
            if (e.getValue().started < cutoff) drop(e.getKey());
    }

    private String token() {
        byte[] b = new byte[16];
        random.nextBytes(b);
        return HexFormat.of().formatHex(b);
    }

    static String safeName(String name) {
        String n = name == null ? "" : name.replace('\\', '/');
        n = n.substring(n.lastIndexOf('/') + 1).replaceAll("[^A-Za-z0-9._ -]", "_").trim();
        if (n.isEmpty()) n = "file";
        return n.length() > 150 ? n.substring(n.length() - 150) : n;
    }

    /** VIDEO, IMAGE, PDF or null, from what the browser says (or the file name when it says nothing). */
    static String kindOf(String contentType, String name) {
        String ct = contentType == null ? "" : contentType.toLowerCase(Locale.ROOT);
        String ext = name.contains(".") ? name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT) : "";
        if (ct.startsWith("video/") || Set.of("mp4", "mov", "webm", "m4v").contains(ext)) return "VIDEO";
        if (Set.of("image/jpeg", "image/png", "image/webp", "image/gif").contains(ct) || Set.of("jpg", "jpeg", "png", "webp", "gif").contains(ext)) return "IMAGE";
        if (ct.equals("application/pdf") || ext.equals("pdf")) return "PDF";
        return null;
    }

    /** The real type of the file, from its first bytes; null when it is not one we share. */
    static String sniff(byte[] h) {
        if (h.length >= 12 && h[4] == 'f' && h[5] == 't' && h[6] == 'y' && h[7] == 'p') {
            String brand = new String(h, 8, 4, java.nio.charset.StandardCharsets.US_ASCII);
            return brand.startsWith("qt") ? "video/quicktime" : "video/mp4";
        }
        if (h.length >= 4 && (h[0] & 0xff) == 0x1A && (h[1] & 0xff) == 0x45 && (h[2] & 0xff) == 0xDF && (h[3] & 0xff) == 0xA3) return "video/webm";
        if (h.length >= 3 && (h[0] & 0xff) == 0xFF && (h[1] & 0xff) == 0xD8 && (h[2] & 0xff) == 0xFF) return "image/jpeg";
        if (h.length >= 4 && (h[0] & 0xff) == 0x89 && h[1] == 'P' && h[2] == 'N' && h[3] == 'G') return "image/png";
        if (h.length >= 4 && h[0] == 'G' && h[1] == 'I' && h[2] == 'F' && h[3] == '8') return "image/gif";
        if (h.length >= 12 && h[0] == 'R' && h[1] == 'I' && h[2] == 'F' && h[3] == 'F' && h[8] == 'W' && h[9] == 'E' && h[10] == 'B' && h[11] == 'P') return "image/webp";
        if (h.length >= 5 && h[0] == '%' && h[1] == 'P' && h[2] == 'D' && h[3] == 'F' && h[4] == '-') return "application/pdf";
        return null;
    }

    static String extFor(String type) {
        return switch (type) {
            case "video/quicktime" -> "mov";
            case "video/webm" -> "webm";
            case "image/jpeg" -> "jpg";
            case "image/png" -> "png";
            case "image/gif" -> "gif";
            case "image/webp" -> "webp";
            case "application/pdf" -> "pdf";
            default -> "mp4";
        };
    }

    private static String trim(String s, int max) {
        String t = s == null ? "" : s.trim();
        return t.length() > max ? t.substring(0, max) : t;
    }

    private static ResponseStatusException bad(String msg) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, msg);
    }
}
