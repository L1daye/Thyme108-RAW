package app.camprobe;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Multi-file .cube library under files/luts with an atomically replaced manifest.json.
 * Internal data file names are derived only from generated ids; user display names are JSON
 * strings and never become paths. All public operations are synchronized and validate before write.
 */
final class ThymeLutLibrary {
    static final String DIR_NAME = "luts";
    static final String MANIFEST_NAME = "manifest.json";
    static final int MANIFEST_SCHEMA = 1;
    static final int MAX_NAME_CHARS = 96;
    static final int MAX_ENTRIES = 256;
    static final int MAX_BUILTINS = 128;
    static final String BUILTIN_PREFIX = "builtin_";
    static final String ASSET_DIR_NAME = "luts";
    static final String BUILTIN_LICENSE = "CC BY-SA 4.0";
    static final String BUILTIN_AUTHOR = "Andrea Volpato";
    private static final String LEGACY_ID = "lut_legacy_imported";

    static final class Entry {
        String id, displayName, fileName;
        String shortName = "", kind = "", description = "", filmProfile = "", printProfile = "";
        String processMode = "", sha256 = "";
        String source = "", category = "", author = "", license = "", sourceUrl = "", sourceCommit = "";
        int size;
        long bytes, createdAt;
        boolean favorite, builtIn, hasHalationHint;
        int order;
        String migratedFrom = "";

        JSONObject toJson() throws Exception {
            JSONObject o = new JSONObject();
            o.put("id", id); o.put("displayName", displayName); o.put("fileName", fileName);
            o.put("size", size); o.put("bytes", bytes); o.put("favorite", favorite);
            o.put("order", order); o.put("createdAt", createdAt);
            if (migratedFrom != null && !migratedFrom.isEmpty()) o.put("migratedFrom", migratedFrom);
            return o;
        }

        JSONObject toPublicJson(boolean selected) throws Exception {
            JSONObject o = toJson();
            o.put("selected", selected);
            o.put("builtIn", builtIn);
            if (builtIn) {
                o.put("shortName", shortName);
                o.put("sha256", sha256);
                o.put("kind", kind);
                o.put("description", description);
                o.put("filmProfile", filmProfile);
                if (printProfile != null && !printProfile.isEmpty()) o.put("printProfile", printProfile);
                o.put("processMode", processMode);
                o.put("source", source);
                o.put("category", category);
                o.put("hasHalationHint", hasHalationHint);
                o.put("readOnly", true);
                o.put("author", author);
                o.put("license", license);
                o.put("sourceUrl", sourceUrl);
                o.put("sourceCommit", sourceCommit);
            }
            return o;
        }
    }

    private final Context app;
    private final File dir, manifestFile, legacyFile;
    private final List<Entry> builtins = new ArrayList<>();
    private final List<Entry> entries = new ArrayList<>();
    // Batch B: parsed cube cache for the live filter strip. The table is immutable once parsed;
    // a small access-ordered LRU keeps the Java heap bounded even for a full 256-entry library.
    static final int CUBE_CACHE_CAPACITY = 32;
    private final LinkedHashMap<String, ThymeCube> cubeCache = new LinkedHashMap<String, ThymeCube>(64, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, ThymeCube> eldest) {
            boolean evict = size() > CUBE_CACHE_CAPACITY;
            if (evict) cubeCacheEvictions++;
            return evict;
        }
    };
    private long cubeCacheHits = 0L, cubeCacheMisses = 0L, cubeCacheInvalidations = 0L;
    private long cubeCacheEvictions = 0L;
    private boolean loaded = false, legacyMigrated = false;
    private String loadError = "", legacyMigratedId = "", builtinError = "";
    private String builtinPackId = "", builtinCommit = "";

    ThymeLutLibrary(Context context) {
        app = context.getApplicationContext();
        File files = app.getFilesDir();
        dir = new File(files, DIR_NAME);
        manifestFile = new File(dir, MANIFEST_NAME);
        legacyFile = new File(new File(files, "looks"), "imported.cube");
    }

    synchronized boolean initialize() {
        if (loaded) return loadError.isEmpty();
        loaded = true;
        try {
            loadBuiltInManifest();
        } catch (Throwable t) {
            builtins.clear();
            builtinError = "内置光谱 LUT 清单损坏: " + t.getMessage();
            ThymeLogger.w("THYME108", "LOOK_LUT_BUILTIN_FAIL " + t);
        }
        try {
            if (!manifestFile.isFile()) {
                entries.clear();
                legacyMigrated = false;
                migrateLegacyIfNeeded();
                return true;
            }
            loadManifest();
            return true;
        } catch (Throwable t) {
            loadError = "LUT 清单损坏，已停止写入以保护原始文件: " + t.getMessage();
            ThymeLogger.w("THYME108", "LOOK_LUT_MANIFEST_FAIL " + t);
            return false;
        }
    }

    synchronized String statusJson() {
        try {
            JSONObject o = new JSONObject();
            o.put("ok", loadError.isEmpty());
            o.put("loaded", loaded);
            o.put("error", loadError);
            o.put("count", builtins.size() + entries.size());
            o.put("userCount", entries.size());
            o.put("builtinCount", builtins.size());
            o.put("builtinError", builtinError);
            o.put("builtinPackId", builtinPackId);
            o.put("builtinCommit", builtinCommit);
            o.put("legacyMigrated", legacyMigrated);
            o.put("legacyMigratedId", legacyMigratedId);
            o.put("dir", DIR_NAME);
            return o.toString();
        } catch (Throwable t) { return "{\"ok\":false}"; }
    }

    synchronized boolean hasLoadError() { return !loadError.isEmpty(); }
    synchronized String loadError() { return loadError; }
    synchronized String builtinError() { return builtinError; }
    synchronized int builtinCount() { return builtins.size(); }
    synchronized boolean legacyMigrated() { return legacyMigrated; }
    synchronized String legacyMigratedId() { return legacyMigratedId; }

    private void ensureReady() {
        if (!loaded) initialize();
        if (!loadError.isEmpty()) throw new IllegalStateException(loadError);
    }

    private static byte[] readAllBounded(InputStream in, int maxBytes) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream(Math.min(maxBytes, 65536));
        byte[] buf = new byte[8192];
        int total = 0, n;
        while ((n = in.read(buf)) > 0) {
            total += n;
            if (total > maxBytes) throw new IOException("数据超过大小上限");
            bos.write(buf, 0, n);
        }
        return bos.toByteArray();
    }

    private static String sha256Hex(byte[] data) throws Exception {
        byte[] d = MessageDigest.getInstance("SHA-256").digest(data);
        StringBuilder sb = new StringBuilder(d.length * 2);
        for (byte b : d) sb.append(String.format(java.util.Locale.US, "%02x", b & 0xff));
        return sb.toString();
    }

    /** Immutable APK-bundled THYMELUT pack; read-only and never written to files/luts. */
    private void loadBuiltInManifest() throws Exception {
        builtins.clear();
        builtinError = "";
        final byte[] raw;
        try (InputStream in = app.getAssets().open(ASSET_DIR_NAME + "/" + MANIFEST_NAME)) {
            raw = readAllBounded(in, 512 * 1024);
        }
        JSONObject root = new JSONObject(new String(raw, StandardCharsets.UTF_8));
        if (root.optInt("schemaVersion", -1) != 2) throw new IOException("builtin schemaVersion invalid");
        if (!root.optBoolean("builtIn", false)) throw new IOException("builtin flag missing");
        if (!BUILTIN_LICENSE.equals(root.optString("license", ""))) throw new IOException("builtin license invalid");
        if (!"THYMELUT".equals(root.optString("format", "")) || root.optInt("formatVersion", -1) != ThymeCube.TLUT_VERSION
                || root.optInt("gridSize", -1) != 25) throw new IOException("builtin binary format invalid");
        Object so = root.opt("sources");
        if (!(so instanceof JSONArray)) throw new IOException("builtin sources missing");
        JSONArray sources = (JSONArray) so;
        Map<String, JSONObject> sourceById = new LinkedHashMap<>();
        for (int i = 0; i < sources.length(); i++) {
            JSONObject s = sources.optJSONObject(i);
            if (s == null) throw new IOException("builtin source not object");
            String sid = s.optString("id", "");
            if (!sid.matches("[A-Z]{2,8}") || sourceById.put(sid, s) != null) throw new IOException("builtin source id invalid");
            if (!s.optString("author", "").isEmpty() && !s.optString("sourceCommit", "").matches("[0-9a-f]{40}"))
                throw new IOException("builtin source commit invalid");
            if (!BUILTIN_LICENSE.equals(s.optString("license", ""))) throw new IOException("builtin source license invalid");
        }
        if (sourceById.isEmpty()) throw new IOException("builtin sources empty");
        Object lo = root.opt("luts");
        if (!(lo instanceof JSONArray)) throw new IOException("builtin luts missing");
        JSONArray arr = (JSONArray) lo;
        if (arr.length() < 1 || arr.length() > MAX_BUILTINS) throw new IOException("builtin count invalid");
        List<Entry> parsed = new ArrayList<>();
        Set<String> ids = new HashSet<>(), files = new HashSet<>();
        for (int i = 0; i < arr.length(); i++) {
            Object oo = arr.opt(i);
            if (!(oo instanceof JSONObject)) throw new IOException("builtin entry " + i + " not object");
            JSONObject o = (JSONObject) oo;
            String id = o.getString("id"), name = cleanName(o.getString("displayName"), "");
            String shortName = cleanName(o.getString("shortName"), "");
            String fn = o.getString("fileName");
            if (!id.matches(BUILTIN_PREFIX + "[A-Za-z0-9_]{1,72}") || id.length() > 80)
                throw new IOException("builtin id invalid");
            if (!fn.matches("[A-Za-z0-9_-]{1,80}\\.tlut") || !fn.equals(id + ".tlut"))
                throw new IOException("builtin fileName invalid");
            if (name.isEmpty() || shortName.isEmpty() || shortName.length() > 24)
                throw new IOException("builtin name invalid");
            if (!ids.add(id) || !files.add(fn)) throw new IOException("builtin duplicate id/fileName");
            int size = o.getInt("size");
            long bytes = o.getLong("bytes");
            if (size != root.optInt("gridSize") || size < 2 || size > ThymeCube.MAX_SIZE) throw new IOException("builtin size invalid");
            if (bytes != (long) ThymeCube.TLUT_HEADER_BYTES + (long) size * size * size * 3L * 2L || bytes > ThymeCube.MAX_BYTES)
                throw new IOException("builtin bytes invalid");
            String sha = o.getString("sha256");
            if (!sha.matches("[0-9a-f]{64}")) throw new IOException("builtin sha256 invalid");
            if (!o.optBoolean("builtIn", false)) throw new IOException("builtin item flag missing");
            String source = o.optString("source", "");
            JSONObject src = sourceById.get(source);
            if (src == null) throw new IOException("builtin source unknown");
            String category = o.optString("category", "");
            if (!category.matches("neg|slide|cine|bw|creative")) throw new IOException("builtin category invalid");
            String film = o.optString("filmProfile", "");
            if (!film.matches("[a-z0-9_]{1,80}")) throw new IOException("builtin filmProfile invalid");
            String print = o.isNull("printProfile") ? "" : o.optString("printProfile", "");
            if (!print.isEmpty() && !print.matches("[a-z0-9_]{1,80}")) throw new IOException("builtin printProfile invalid");
            String process = o.optString("processMode", "");
            if (!process.matches("[a-z0-9_]{1,80}")) throw new IOException("builtin processMode invalid");
            if (!(o.opt("hasHalationHint") instanceof Boolean)) throw new IOException("builtin halation hint invalid");
            if (!o.optString("author", "").equals(src.optString("author", ""))
                    || !o.optString("license", "").equals(BUILTIN_LICENSE)
                    || !o.optString("sourceUrl", "").equals(src.optString("sourceUrl", ""))
                    || !o.optString("sourceCommit", "").equals(src.optString("sourceCommit", "")))
                throw new IOException("builtin provenance mismatch");
            Entry e = new Entry();
            e.id = id; e.displayName = name; e.shortName = shortName; e.fileName = fn;
            e.size = size; e.bytes = bytes; e.sha256 = sha; e.builtIn = true;
            e.favorite = false; e.order = i; e.createdAt = 0L;
            e.kind = o.optString("kind", ""); e.description = o.optString("description", "");
            e.filmProfile = film; e.printProfile = print; e.processMode = process;
            e.source = source; e.category = category; e.hasHalationHint = o.optBoolean("hasHalationHint", false);
            e.author = src.optString("author", ""); e.license = BUILTIN_LICENSE;
            e.sourceUrl = src.optString("sourceUrl", ""); e.sourceCommit = src.optString("sourceCommit", "");
            if (e.description.length() > 240) e.description = e.description.substring(0, 240);
            parsed.add(e);
        }
        builtins.addAll(parsed);
        loadBuiltinFavorites();
        builtinPackId = root.optString("packId", "");
        JSONObject primary = sourceById.get("SPK");
        if (primary == null) primary = sources.optJSONObject(0);
        builtinCommit = primary.optString("sourceCommit", "");
    }

    /** Built-in stars live only in thyme108_prefs; the APK assets and user manifest stay read-only/untouched. */
    private void loadBuiltinFavorites() {
        String raw = app.getSharedPreferences(ThymeSettings.PREFS_NAME, Context.MODE_PRIVATE)
                .getString(ThymeSettings.PREF_FAVORITE_BUILTIN_LUT_IDS, "");
        Set<String> ids = new HashSet<>();
        if (raw != null && !raw.trim().isEmpty()) {
            try {
                JSONArray arr = new JSONArray(raw);
                for (int i = 0; i < arr.length(); i++) ids.add(arr.optString(i, ""));
            } catch (Throwable ignored) {}
        }
        boolean dirty = false;
        Set<String> known = new HashSet<>();
        for (Entry e : builtins) {
            known.add(e.id);
            e.favorite = ids.contains(e.id);
        }
        for (String id : ids) if (!known.contains(id)) dirty = true;
        if (dirty) {
            try { saveBuiltinFavorites(); } catch (Throwable ignored) {}
        }
    }

    private void saveBuiltinFavorites() throws IOException {
        JSONArray arr = new JSONArray();
        for (Entry e : builtins) if (e.favorite) arr.put(e.id);
        boolean ok = app.getSharedPreferences(ThymeSettings.PREFS_NAME, Context.MODE_PRIVATE).edit()
                .putString(ThymeSettings.PREF_FAVORITE_BUILTIN_LUT_IDS, arr.toString()).commit();
        if (!ok) throw new IOException("内置收藏持久化失败");
    }

    private void loadManifest() throws Exception {
        if (manifestFile.length() <= 0 || manifestFile.length() > 1024 * 1024) throw new IOException("manifest size invalid");
        JSONObject root = new JSONObject(new String(Files.readAllBytes(manifestFile.toPath()), StandardCharsets.UTF_8));
        if (root.optInt("schemaVersion", -1) != MANIFEST_SCHEMA) throw new IOException("manifest schemaVersion invalid");
        Object lo = root.opt("luts");
        if (!(lo instanceof JSONArray)) throw new IOException("manifest luts missing");
        JSONArray arr = (JSONArray) lo;
        if (arr.length() > MAX_ENTRIES) throw new IOException("manifest too many LUTs");
        List<Entry> parsed = new ArrayList<>();
        Set<String> ids = new HashSet<>(), files = new HashSet<>();
        for (int i = 0; i < arr.length(); i++) {
            Object oo = arr.opt(i);
            if (!(oo instanceof JSONObject)) throw new IOException("manifest entry " + i + " not object");
            JSONObject o = (JSONObject) oo;
            String id = o.getString("id"), name = o.getString("displayName"), fn = o.getString("fileName");
            if (!id.matches("[A-Za-z0-9_-]{1,80}")) throw new IOException("manifest id invalid");
            if (id.startsWith(BUILTIN_PREFIX)) throw new IOException("manifest id uses reserved builtin prefix");
            if (!fn.matches("[A-Za-z0-9_-]{1,80}\\.cube") || !fn.equals(id + ".cube")) throw new IOException("manifest fileName invalid");
            if (!ids.add(id) || !files.add(fn)) throw new IOException("manifest duplicate id/fileName");
            int size = o.getInt("size");
            long bytes = o.getLong("bytes"), created = o.getLong("createdAt");
            if (size < 2 || size > ThymeCube.MAX_SIZE) throw new IOException("manifest size invalid");
            if (bytes <= 0 || bytes > ThymeCube.MAX_BYTES) throw new IOException("manifest bytes invalid");
            if (!(o.opt("favorite") instanceof Boolean)) throw new IOException("manifest favorite invalid");
            int order = o.getInt("order");
            if (order < 0 || created < 0) throw new IOException("manifest order/createdAt invalid");
            Entry e = new Entry();
            e.id = id; e.displayName = cleanName(name, ""); e.fileName = fn; e.size = size;
            e.bytes = bytes; e.favorite = o.getBoolean("favorite"); e.order = order; e.createdAt = created;
            e.migratedFrom = o.optString("migratedFrom", "");
            parsed.add(e);
        }
        parsed.sort(Comparator.comparingInt(e -> e.order));
        for (int i = 0; i < parsed.size(); i++) parsed.get(i).order = i;
        entries.clear();
        entries.addAll(parsed);
        legacyMigrated = root.optBoolean("legacyMigrated", false);
        for (Entry e : entries) if (LEGACY_ID.equals(e.id) && !e.migratedFrom.isEmpty()) {
            legacyMigrated = true;
            legacyMigratedId = e.id;
        }
    }

    private void migrateLegacyIfNeeded() {
        if (legacyMigrated || !legacyFile.isFile()) return;
        try {
            long len = legacyFile.length();
            if (len <= 0 || len > ThymeCube.MAX_BYTES) throw new IllegalArgumentException("legacy cube size invalid");
            byte[] bytes = Files.readAllBytes(legacyFile.toPath());
            ThymeCube cube = ThymeCube.parse(bytes, legacyFile.getName());
            SharedPreferences prefs = app.getSharedPreferences(ThymeSettings.PREFS_NAME, Context.MODE_PRIVATE);
            String savedName = prefs.getString(ThymeSettings.PREF_CUBE_NAME, "imported.cube");
            String display = uniqueName(cleanName(savedName, "imported.cube"), "");
            ensureDir();
            Entry e = new Entry();
            e.id = LEGACY_ID; e.displayName = display; e.fileName = LEGACY_ID + ".cube";
            e.size = cube.size; e.bytes = bytes.length; e.createdAt = legacyFile.lastModified() > 0 ? legacyFile.lastModified() : System.currentTimeMillis();
            e.favorite = false; e.order = entries.size(); e.migratedFrom = "looks/imported.cube";
            File dst = dataFile(e);
            writeAtomically(dst, bytes);
            entries.add(e);
            legacyMigrated = true;
            legacyMigratedId = e.id;
            try {
                saveManifest();
            } catch (Throwable t) {
                entries.remove(e);
                legacyMigrated = false;
                legacyMigratedId = "";
                try { Files.deleteIfExists(dst.toPath()); } catch (Throwable ignored) {}
                throw t;
            }
            ThymeLogger.event("LOOK_LUT_MIGRATE", "ok=true source=looks/imported.cube id=" + e.id
                    + " displayName=" + e.displayName + " size=" + e.size + " bytes=" + e.bytes
                    + " originalRetained=true legacyMigrated=true");
        } catch (Throwable t) {
            ThymeLogger.w("THYME108", "LOOK_LUT_MIGRATE ok=false source=looks/imported.cube originalRetained=true reason=" + t.getMessage());
        }
    }

    private void ensureDir() throws IOException {
        if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) throw new IOException("mkdir luts failed");
    }

    private File dataFile(Entry e) { return new File(dir, e.fileName); }

    private static void writeAtomically(File dst, byte[] bytes) throws IOException {
        File parent = dst.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs() && !parent.isDirectory()) throw new IOException("mkdir failed");
        File tmp = new File(parent, dst.getName() + ".tmp");
        FileOutputStream out = new FileOutputStream(tmp);
        try { out.write(bytes); out.flush(); out.getFD().sync(); } finally { out.close(); }
        try {
            Files.move(tmp.toPath(), dst.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException am) {
            Files.move(tmp.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (Throwable t) {
            try { Files.deleteIfExists(tmp.toPath()); } catch (Throwable ignored) {}
            throw t instanceof IOException ? (IOException) t : new IOException(t);
        }
    }

    private void saveManifest() throws IOException {
        ensureDir();
        try {
            JSONObject root = new JSONObject();
            root.put("schemaVersion", MANIFEST_SCHEMA);
            root.put("legacyMigrated", legacyMigrated);
            JSONArray arr = new JSONArray();
            for (Entry e : entries) arr.put(e.toJson());
            root.put("luts", arr);
            writeAtomically(manifestFile, root.toString(2).getBytes(StandardCharsets.UTF_8));
        } catch (IOException ioe) {
            throw ioe;
        } catch (Throwable t) {
            throw new IOException("manifest serialize failed: " + t.getMessage(), t);
        }
    }

    private static String cleanName(String raw, String fallback) {
        String s = raw == null ? "" : raw.trim();
        if (s.isEmpty()) s = fallback;
        if (s.length() > MAX_NAME_CHARS) s = s.substring(0, MAX_NAME_CHARS).trim();
        for (int i = 0; i < s.length(); i++) if (Character.isISOControl(s.charAt(i))) throw new IllegalArgumentException("LUT 名称含控制字符");
        return s;
    }

    private String uniqueName(String base, String exceptId) {
        String candidate = base;
        for (int n = 2; ; n++) {
            boolean clash = false;
            for (Entry e : builtins) if (e.displayName.equalsIgnoreCase(candidate)) { clash = true; break; }
            for (Entry e : entries) if (!e.id.equals(exceptId) && e.displayName.equalsIgnoreCase(candidate)) { clash = true; break; }
            if (!clash) return candidate;
            String suffix = " (" + n + ")";
            int room = Math.max(1, MAX_NAME_CHARS - suffix.length());
            String stem = base.length() > room ? base.substring(0, room).trim() : base;
            candidate = stem + suffix;
        }
    }

    private Entry find(String id) {
        if (id != null) for (Entry e : builtins) if (e.id.equals(id)) return e;
        if (id != null) for (Entry e : entries) if (e.id.equals(id)) return e;
        return null;
    }

    synchronized List<Entry> list() {
        ensureReady();
        List<Entry> all = new ArrayList<>(builtins.size() + entries.size());
        all.addAll(builtins); all.addAll(entries);
        return Collections.unmodifiableList(all);
    }

    synchronized int size() { ensureReady(); return builtins.size() + entries.size(); }

    synchronized Entry get(String id) { ensureReady(); return find(id); }

    synchronized boolean exists(String id) { return id != null && !id.isEmpty() && find(id) != null; }

    synchronized JSONObject listJson(String activeLutId) throws Exception {
        ensureReady();
        JSONObject o = new JSONObject();
        o.put("ok", true); o.put("count", builtins.size() + entries.size());
        o.put("userCount", entries.size()); o.put("builtinCount", builtins.size());
        o.put("builtinPackId", builtinPackId); o.put("builtinCommit", builtinCommit);
        o.put("activeLutId", activeLutId == null ? "" : activeLutId);
        o.put("legacyMigrated", legacyMigrated); o.put("legacyMigratedId", legacyMigratedId);
        JSONArray arr = new JSONArray();
        for (Entry e : builtins) arr.put(e.toPublicJson(e.id.equals(activeLutId)));
        for (Entry e : entries) arr.put(e.toPublicJson(e.id.equals(activeLutId)));
        o.put("luts", arr);
        return o;
    }

    private byte[] readBuiltInBytes(Entry e) throws Exception {
        final byte[] bytes;
        try (InputStream in = app.getAssets().open(ASSET_DIR_NAME + "/" + e.fileName)) {
            bytes = readAllBounded(in, ThymeCube.MAX_BYTES);
        }
        if (bytes.length != e.bytes) throw new IOException("内置 LUT 文件长度与清单不一致");
        if (!sha256Hex(bytes).equalsIgnoreCase(e.sha256)) throw new IOException("内置 LUT SHA-256 校验失败");
        return bytes;
    }

    synchronized ThymeCube readCube(String id) throws Exception {
        ensureReady();
        Entry e = find(id);
        if (e == null) throw new IllegalArgumentException("LUT 不存在: " + id);
        if (e.builtIn) {
            ThymeCube cube = ThymeCube.parseTlut(readBuiltInBytes(e), e.displayName);
            if (cube.size != e.size) throw new IOException("LUT 网格尺寸与清单不一致");
            return cube;
        }
        File f = dataFile(e);
        if (!f.isFile()) throw new IOException("LUT 数据文件缺失");
        long len = f.length();
        if (len <= 0 || len > ThymeCube.MAX_BYTES || len != e.bytes) throw new IOException("LUT 文件长度与清单不一致");
        ThymeCube cube = ThymeCube.parse(Files.readAllBytes(f.toPath()), e.displayName);
        if (cube.size != e.size) throw new IOException("LUT 网格尺寸与清单不一致");
        return cube;
    }

    /**
     * Batch B hot path: one parsed, immutable cube per id, bounded by CUBE_CACHE_CAPACITY.
     * Disk is touched only on a miss; repeated 140 ms strip renders never re-read or re-parse.
     */
    synchronized ThymeCube readCubeCached(String id) throws Exception {
        ensureReady();
        Entry e = find(id);
        if (e == null) throw new IllegalArgumentException("LUT 不存在: " + id);
        ThymeCube cached = cubeCache.get(id);
        if (cached != null) {
            cubeCacheHits++;
            return cached;
        }
        cubeCacheMisses++;
        ThymeCube parsed = readCube(id);
        cubeCache.put(id, parsed);
        return parsed;
    }

    /** Removes one parsed table after any library mutation; live previews finish on their immutable ref. */
    synchronized void invalidateCubeCache(String id) {
        if (id != null && cubeCache.remove(id) != null) cubeCacheInvalidations++;
    }

    synchronized void invalidateAllCubeCache() {
        if (!cubeCache.isEmpty()) {
            cubeCacheInvalidations += cubeCache.size();
            cubeCache.clear();
        }
    }

    synchronized JSONObject cubeCacheStats() {
        try {
            JSONObject o = new JSONObject();
            o.put("capacity", CUBE_CACHE_CAPACITY);
            o.put("size", cubeCache.size());
            o.put("hits", cubeCacheHits);
            o.put("misses", cubeCacheMisses);
            o.put("evictions", cubeCacheEvictions);
            o.put("invalidations", cubeCacheInvalidations);
            return o;
        } catch (Throwable t) {
            return new JSONObject();
        }
    }

    synchronized Entry importBytes(byte[] bytes, String requestedName) throws Exception {
        ensureReady();
        if (entries.size() >= MAX_ENTRIES) throw new IllegalStateException("LUT 数量已达上限 " + MAX_ENTRIES);
        ThymeCube cube = ThymeCube.parse(bytes, requestedName);
        String display = uniqueName(cleanName(requestedName, "custom.cube"), "");
        Entry e = new Entry();
        String rand = UUID.randomUUID().toString().replace("-", "");
        e.id = "lut_" + rand; e.displayName = display; e.fileName = e.id + ".cube";
        e.size = cube.size; e.bytes = bytes.length; e.favorite = false; e.order = entries.size(); e.createdAt = System.currentTimeMillis();
        ensureDir();
        File dst = dataFile(e);
        writeAtomically(dst, bytes);
        entries.add(e);
        try {
            saveManifest();
        } catch (Throwable t) {
            entries.remove(e);
            try { Files.deleteIfExists(dst.toPath()); } catch (Throwable ignored) {}
            throw t;
        }
        invalidateCubeCache(e.id);
        return e;
    }

    synchronized Entry rename(String id, String rawName) throws Exception {
        ensureReady();
        Entry e = find(id);
        if (e == null) throw new IllegalArgumentException("LUT 不存在: " + id);
        if (e.builtIn) throw new IllegalStateException("内置光谱胶片为只读，不能重命名");
        String old = e.displayName;
        e.displayName = uniqueName(cleanName(rawName, ""), id);
        try { saveManifest(); } catch (Throwable t) { e.displayName = old; throw t; }
        invalidateCubeCache(id);
        return e;
    }

    synchronized Entry toggleFavorite(String id) throws Exception {
        ensureReady();
        Entry e = find(id);
        if (e == null) throw new IllegalArgumentException("LUT 不存在: " + id);
        if (e.builtIn) {
            e.favorite = !e.favorite;
            try { saveBuiltinFavorites(); } catch (Throwable t) { e.favorite = !e.favorite; throw t; }
            return e;
        }
        e.favorite = !e.favorite;
        try { saveManifest(); } catch (Throwable t) { e.favorite = !e.favorite; throw t; }
        invalidateCubeCache(id);
        return e;
    }

    private void renumber() { for (int i = 0; i < entries.size(); i++) entries.get(i).order = i; }

    synchronized Entry move(String id, int newIndex) throws Exception {
        ensureReady();
        Entry e = find(id);
        if (e == null) throw new IllegalArgumentException("LUT 不存在: " + id);
        if (e.builtIn) throw new IllegalStateException("内置光谱胶片为只读，不能移动顺序");
        List<Entry> before = new ArrayList<>(entries);
        entries.remove(e);
        int target = Math.max(0, Math.min(entries.size(), newIndex));
        entries.add(target, e);
        renumber();
        try { saveManifest(); } catch (Throwable t) { entries.clear(); entries.addAll(before); renumber(); throw t; }
        invalidateCubeCache(id);
        return e;
    }

    synchronized void reorder(List<String> orderedIds) throws Exception {
        ensureReady();
        if (orderedIds == null || orderedIds.size() != entries.size()) throw new IllegalArgumentException("排序 id 数量与库不一致");
        List<Entry> next = new ArrayList<>(entries.size());
        Set<String> seen = new HashSet<>();
        for (String id : orderedIds) {
            if (id == null || !seen.add(id)) throw new IllegalArgumentException("排序 id 重复或为空");
            Entry e = find(id);
            if (e == null) throw new IllegalArgumentException("排序包含未知 LUT: " + id);
            if (e.builtIn) throw new IllegalStateException("内置光谱胶片为只读，不能重排");
            next.add(e);
        }
        List<Entry> before = new ArrayList<>(entries);
        entries.clear(); entries.addAll(next); renumber();
        try { saveManifest(); } catch (Throwable t) { entries.clear(); entries.addAll(before); renumber(); throw t; }
        invalidateAllCubeCache();
    }

    synchronized Entry delete(String id) throws Exception {
        ensureReady();
        Entry e = find(id);
        if (e == null) throw new IllegalArgumentException("LUT 不存在: " + id);
        if (e.builtIn) throw new IllegalStateException("内置光谱胶片为只读，不能删除");
        List<Entry> before = new ArrayList<>(entries);
        File src = dataFile(e), trash = new File(dir, e.fileName + ".deleting");
        if (trash.exists()) Files.deleteIfExists(trash.toPath());
        boolean moved = false;
        if (src.exists()) {
            try { Files.move(src.toPath(), trash.toPath(), StandardCopyOption.REPLACE_EXISTING); moved = true; }
            catch (Throwable t) { throw new IOException("无法移走 LUT 数据文件: " + t.getMessage(), t); }
        }
        entries.remove(e); renumber();
        try { saveManifest(); }
        catch (Throwable t) {
            entries.clear(); entries.addAll(before); renumber();
            if (moved) try { Files.move(trash.toPath(), src.toPath(), StandardCopyOption.REPLACE_EXISTING); } catch (Throwable ignored) {}
            throw t;
        }
        if (moved) try { Files.deleteIfExists(trash.toPath()); } catch (Throwable ignored) {}
        invalidateCubeCache(id);
        return e;
    }
}
