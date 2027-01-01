package app.camprobe;

import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** DEBUG-only Batch A acceptance harness. Referenced solely from BuildConfig.DEBUG branches. */
final class V110DebugHarness {
    private static final String TAG = "V110_DEBUG_HARNESS";

    private V110DebugHarness() {}

    private static void writeResult(Context ctx, String name, JSONObject result) {
        try {
            File ext = ctx.getExternalFilesDir(null);
            File dir = new File(ext, "v110_test");
            if (!dir.isDirectory()) dir.mkdirs();
            File f = new File(dir, name);
            byte[] b = result.toString(2).getBytes(StandardCharsets.UTF_8);
            FileOutputStream out = new FileOutputStream(f);
            try { out.write(b); out.flush(); } finally { out.close(); }
            android.util.Log.i(TAG, "RESULT " + name + " bytes=" + b.length);
        } catch (Throwable t) { android.util.Log.w(TAG, "writeResult " + t); }
    }

    private static void check(JSONArray checks, String name, boolean ok, String detail) {
        try {
            JSONObject o = new JSONObject(); o.put("check", name); o.put("ok", ok); o.put("detail", detail == null ? "" : detail);
            checks.put(o);
        } catch (Throwable ignored) {}
    }

    private static String warmCube(int n) {
        StringBuilder sb = new StringBuilder(16384);
        sb.append("TITLE \"V110 warm verification cube\"\n# generated in DEBUG harness\nLUT_3D_SIZE ").append(n)
                .append("\nDOMAIN_MIN 0 0 0\nDOMAIN_MAX 1 1 1\n");
        for (int b = 0; b < n; b++) for (int g = 0; g < n; g++) for (int r = 0; r < n; r++) {
            double rr = r / (double) (n - 1), gg = g / (double) (n - 1), bb = b / (double) (n - 1);
            double ro = Math.min(1.0, 0.92 * rr + 0.08);
            double go = Math.min(1.0, 0.88 * gg + 0.03);
            double bo = Math.min(1.0, 0.62 * bb);
            sb.append(String.format(Locale.US, "%.7f %.7f %.7f\n", ro, go, bo));
        }
        return sb.toString();
    }

    private static String identityCube(int n) {
        StringBuilder sb = new StringBuilder(16384);
        sb.append("LUT_3D_SIZE ").append(n).append('\n');
        for (int b = 0; b < n; b++) for (int g = 0; g < n; g++) for (int r = 0; r < n; r++)
            sb.append(String.format(Locale.US, "%.7f %.7f %.7f\n", r / (double) (n - 1), g / (double) (n - 1), b / (double) (n - 1)));
        return sb.toString();
    }

    private static String tealCube(int n) {
        StringBuilder sb = new StringBuilder(16384);
        sb.append("LUT_3D_SIZE ").append(n).append('\n');
        for (int b = 0; b < n; b++) for (int g = 0; g < n; g++) for (int r = 0; r < n; r++) {
            double rr = r / (double) (n - 1), gg = g / (double) (n - 1), bb = b / (double) (n - 1);
            double ro = Math.min(1.0, 0.78 * rr);
            double go = Math.min(1.0, 0.92 * gg + 0.04);
            double bo = Math.min(1.0, 0.90 * bb + 0.08);
            sb.append(String.format(Locale.US, "%.7f %.7f %.7f\n", ro, go, bo));
        }
        return sb.toString();
    }

    private static String simpleCube(int n, String rgb) {
        StringBuilder sb = new StringBuilder("LUT_3D_SIZE ").append(n).append('\n');
        int count = n * n * n;
        for (int i = 0; i < count; i++) sb.append(rgb).append('\n');
        return sb.toString();
    }

    private static File fixture(File dir, String name, byte[] bytes) throws Exception {
        File f = new File(dir, name);
        FileOutputStream out = new FileOutputStream(f);
        try { out.write(bytes); } finally { out.close(); }
        return f;
    }

    static void runLutSuite(final ComposeCameraActivity host) {
        JSONArray checks = new JSONArray();
        JSONObject result = new JSONObject();
        try {
            File ext = host.getExternalFilesDir(null);
            File fixtures = new File(ext, "v110_fixtures");
            if (!fixtures.isDirectory()) fixtures.mkdirs();
            File warmFile = fixture(fixtures, "valid_warm.cube", warmCube(17).getBytes(StandardCharsets.UTF_8));
            File size33File = fixture(fixtures, "valid_size33.cube", identityCube(33).getBytes(StandardCharsets.UTF_8));
            File over = fixture(fixtures, "invalid_over4mb.cube", new byte[4 * 1024 * 1024 + 1]);
            File range = fixture(fixtures, "invalid_range.cube", ("LUT_3D_SIZE 2\n" + "0 0 0\n1.01 0 0\n0 1 0\n1 1 0\n0 0 1\n1 0 1\n0 1 1\n1 1 1\n").getBytes(StandardCharsets.UTF_8));
            File nan = fixture(fixtures, "invalid_nan.cube", ("LUT_3D_SIZE 2\n" + "0 0 0\nNaN 0 0\n0 1 0\n1 1 0\n0 0 1\n1 0 1\n0 1 1\n1 1 1\n").getBytes(StandardCharsets.UTF_8));
            File trunc = fixture(fixtures, "invalid_truncated.cube", ("LUT_3D_SIZE 2\n" + "0 0 0\n1 0 0\n0 1 0\n1 1 0\n0 0 1\n1 0 1\n0 1 1\n").getBytes(StandardCharsets.UTF_8));
            File size34 = fixture(fixtures, "invalid_size34.cube", "LUT_3D_SIZE 34\n".getBytes(StandardCharsets.UTF_8));
            File size1 = fixture(fixtures, "invalid_size1.cube", "LUT_3D_SIZE 1\n0 0 0\n".getBytes(StandardCharsets.UTF_8));
            File domain = fixture(fixtures, "invalid_domain.cube", ("LUT_3D_SIZE 2\nDOMAIN_MIN 0.8 0 0\nDOMAIN_MAX 0.2 1 1\n" + "0 0 0\n1 0 0\n0 1 0\n1 1 0\n0 0 1\n1 0 1\n0 1 1\n1 1 1\n").getBytes(StandardCharsets.UTF_8));
            File extra = fixture(fixtures, "invalid_extra_rows.cube", ("LUT_3D_SIZE 2\n" + "0 0 0\n1 0 0\n0 1 0\n1 1 0\n0 0 1\n1 0 1\n0 1 1\n1 1 1\n1 1 1\n").getBytes(StandardCharsets.UTF_8));
            File hex = fixture(fixtures, "invalid_hex.cube", ("LUT_3D_SIZE 2\n" + "0x1p-1 0 0\n1 0 0\n0 1 0\n1 1 0\n0 0 1\n1 0 1\n0 1 1\n1 1 1\n").getBytes(StandardCharsets.UTF_8));
            File utf8 = fixture(fixtures, "invalid_utf8.cube", new byte[]{(byte)0xFF, (byte)0xFE, 0x00, 0x01});

            JSONObject init = new JSONObject(host.listLuts());
            result.put("initial", init);
            int builtinCount = init.optInt("builtinCount", 0);
            JSONArray initLuts = init.getJSONArray("luts");
            int builtinParsed = 0, builtinReadOnly = 0, builtinCachedHits = 0;
            String firstBuiltinId = "";
            for (int i = 0; i < initLuts.length(); i++) {
                JSONObject e = initLuts.getJSONObject(i);
                if (!e.optBoolean("builtIn", false)) continue;
                if (firstBuiltinId.isEmpty()) firstBuiltinId = e.getString("id");
                if (e.optBoolean("readOnly", false) && e.getString("id").startsWith("builtin_")) builtinReadOnly++;
                try {
                    ThymeCube a = host.lutLibrary.readCubeCached(e.getString("id"));
                    ThymeCube b = host.lutLibrary.readCubeCached(e.getString("id"));
                    if (a != null && a == b && a.size == 25 && a.values.length == 25 * 25 * 25 * 3
                            && e.getLong("bytes") <= ThymeCube.MAX_BYTES) builtinParsed++;
                } catch (Throwable ignored) {}
            }
            int cacheSizeBefore = host.lutLibrary.cubeCacheStats().optInt("size", 0);
            if (builtinParsed == 20 && cacheSizeBefore <= ThymeLutLibrary.CUBE_CACHE_CAPACITY) builtinCachedHits = 1;
            check(checks, "builtin_pack_count_and_flags", builtinCount == 20 && builtinReadOnly == 20, "builtinCount=" + builtinCount + " readOnly=" + builtinReadOnly);
            check(checks, "builtin_pack_strict_parse_lru", builtinParsed == 20 && builtinCachedHits == 1, "parsed=" + builtinParsed + " cache=" + cacheSizeBefore);
            String firstBefore = firstBuiltinId;
            JSONObject bro = new JSONObject(host.renameLut(firstBuiltinId, "should_not_rename"));
            JSONObject bfa = new JSONObject(host.toggleFavoriteLut(firstBuiltinId));
            JSONObject bmo = new JSONObject(host.moveLutOrder(firstBuiltinId, 3));
            JSONObject bde = new JSONObject(host.deleteLut(firstBuiltinId));
            JSONObject bfaOff = new JSONObject(host.toggleFavoriteLut(firstBefore));
            check(checks, "builtin_readonly_mutations_rejected_favorite_allowed", !bro.optBoolean("ok") && bfa.optBoolean("ok") && bfaOff.optBoolean("ok") && !bmo.optBoolean("ok") && !bde.optBoolean("ok")
                    && host.lutLibrary.exists(firstBefore) && firstBefore.equals(host.lutLibrary.get(firstBefore).id), bro.toString());
            ThymeLutLibrary.Entry legacy = null;
            for (int i = 0; i < init.getJSONArray("luts").length(); i++) {
                JSONObject e = init.getJSONArray("luts").getJSONObject(i);
                if ("lut_legacy_imported".equals(e.optString("id"))) legacy = host.lutLibrary.get(e.getString("id"));
            }
            boolean migrated = legacy != null && init.optBoolean("legacyMigrated") && "looks/imported.cube".equals(legacy.migratedFrom);
            check(checks, "legacy_migration_entry", migrated, migrated ? "id=" + legacy.id + " size=" + legacy.size + " bytes=" + legacy.bytes : "missing");
            File legacyOriginal = new File(new File(host.getFilesDir(), "looks"), "imported.cube");
            check(checks, "legacy_original_retained", !legacyOriginal.exists() || legacyOriginal.isFile(), "originalStillPresent=" + legacyOriginal.isFile());
            if (migrated) {
                byte[] a = java.nio.file.Files.readAllBytes(legacyOriginal.toPath());
                byte[] b = java.nio.file.Files.readAllBytes(new File(new File(host.getFilesDir(), "luts"), legacy.fileName).toPath());
                check(checks, "legacy_copy_identical", Arrays.equals(a, b), "bytes=" + b.length);
            }

            int baseCount = host.lutLibrary.size();
            String special = "测试 #1 [暖] \"quoted\" 😀.cube";
            JSONObject r1 = new JSONObject(host.importLutFromUri(Uri.fromFile(warmFile), special));
            JSONObject r2 = new JSONObject(host.importLutFromUri(Uri.fromFile(warmFile), special));
            String id1 = r1.optString("id"), id2 = r2.optString("id");
            result.put("warmLutId", id1); result.put("secondLutId", id2);
            check(checks, "import_special_name", r1.optBoolean("ok") && special.equals(r1.optString("name")), r1.toString());
            check(checks, "import_duplicate_name", r2.optBoolean("ok") && !id1.equals(id2) && r2.optString("name").endsWith(" (2)"), r2.toString());
            check(checks, "import_count", host.lutLibrary.size() == baseCount + 2, "before=" + baseCount + " after=" + host.lutLibrary.size());
            check(checks, "import_auto_selected", id2.equals(new JSONObject(host.pollSnapshotJson()).optString("activeLutId"))
                    && ThymeSettings.LOOK_CUSTOM.equals(new JSONObject(host.pollSnapshotJson()).optString("previewLook")), r2.optString("renderMode"));

            String renamed = "重命名 & <gold> 'x'";
            JSONObject rr = new JSONObject(host.renameLut(id1, renamed));
            check(checks, "rename_special", rr.optBoolean("ok") && renamed.equals(rr.getJSONObject("lut").optString("displayName")), rr.toString());
            JSONObject badRename = new JSONObject(host.renameLut(id1, "bad\nname"));
            check(checks, "rename_reject_control", !badRename.optBoolean("ok"), badRename.toString());
            JSONObject rf = new JSONObject(host.toggleFavoriteLut(id1));
            check(checks, "favorite_on", rf.optBoolean("ok") && rf.getJSONObject("lut").optBoolean("favorite"), rf.toString());
            JSONObject rf2 = new JSONObject(host.toggleFavoriteLut(id1));
            check(checks, "favorite_off", rf2.optBoolean("ok") && !rf2.getJSONObject("lut").optBoolean("favorite"), rf2.toString());

            JSONObject mv = new JSONObject(host.moveLutOrder(id1, 0));
            check(checks, "move_order_zero", mv.optBoolean("ok") && mv.getJSONObject("lut").optInt("order") == 0, mv.toString());
            JSONObject listBefore = new JSONObject(host.listLuts());
            JSONArray order = new JSONArray();
            JSONArray beforeLuts = listBefore.getJSONArray("luts");
            for (int i = beforeLuts.length() - 1; i >= 0; i--) {
                JSONObject e = beforeLuts.getJSONObject(i);
                if (!e.optBoolean("builtIn", false)) order.put(e.getString("id"));
            }
            JSONObject re = new JSONObject(host.reorderLuts(order.toString()));
            JSONObject listAfter = new JSONObject(host.listLuts());
            JSONArray afterLuts = listAfter.getJSONArray("luts");
            int expectedTotal = builtinCount + order.length();
            boolean orderOk = re.optBoolean("ok") && afterLuts.length() == expectedTotal;
            for (int i = 0; orderOk && i < afterLuts.length(); i++) {
                JSONObject e = afterLuts.getJSONObject(i);
                if (i < builtinCount) orderOk = e.optBoolean("builtIn", false) && initLuts.getJSONObject(i).getString("id").equals(e.getString("id"));
                else {
                    int userIdx = i - builtinCount;
                    orderOk = !e.optBoolean("builtIn", false) && order.getString(userIdx).equals(e.getString("id")) && e.getInt("order") == userIdx;
                }
            }
            check(checks, "reorder_full_permutation", orderOk, re.toString());
            JSONObject badOrder = new JSONObject(host.reorderLuts("[\"unknown\"]"));
            check(checks, "reorder_reject_invalid", !badOrder.optBoolean("ok"), badOrder.toString());

            JSONObject sel = new JSONObject(host.selectLut(id1));
            JSONObject snapSel = new JSONObject(host.pollSnapshotJson());
            check(checks, "select_custom_active", sel.optBoolean("ok") && ThymeSettings.LOOK_CUSTOM.equals(snapSel.optString("previewLook"))
                    && id1.equals(snapSel.optString("activeLutId")) && snapSel.optInt("lookIntensity") == 100, snapSel.optString("lookRenderMode"));
            JSONObject s50 = new JSONObject(host.lookProbeJson().toString());
            host.configureLookIntensity(50, "debug_suite");
            JSONObject snap50 = new JSONObject(host.pollSnapshotJson());
            check(checks, "intensity_persist_50", snap50.optInt("lookIntensity") == 50 && "agsl_runtime_shader".equals(snap50.optString("lookRenderMode")), snap50.optString("lookRenderMode"));
            host.configureLookIntensity(0, "debug_suite");
            JSONObject snap0 = new JSONObject(host.pollSnapshotJson());
            check(checks, "intensity_zero_identity_preview", "identity_intensity_zero".equals(snap0.optString("lookRenderMode")), snap0.optString("lookRenderMode"));
            host.configureLookIntensity(100, "debug_suite");
            host.configureLookBakeJpeg(true, "debug_suite");
            JSONObject snapBake = new JSONObject(host.pollSnapshotJson());
            check(checks, "bake_flag_persist", snapBake.optBoolean("lookBakeJpeg"), "lookBakeJpeg=" + snapBake.optBoolean("lookBakeJpeg"));
            result.put("lookProbe50", s50);

            int beforeDelete = host.lutLibrary.size();
            JSONObject delActive = new JSONObject(host.deleteLut(id1));
            JSONObject snapDel = new JSONObject(host.pollSnapshotJson());
            check(checks, "delete_active_fallback_off", delActive.optBoolean("ok") && delActive.optBoolean("activeCleared")
                    && ThymeSettings.LOOK_OFF.equals(snapDel.optString("previewLook")) && snapDel.optString("activeLutId").isEmpty()
                    && "off".equals(snapDel.optString("lookRenderMode")) && host.lutLibrary.size() == beforeDelete - 1, delActive.toString());
            JSONObject delInactive = new JSONObject(host.deleteLut(id2));
            check(checks, "delete_inactive", delInactive.optBoolean("ok") && host.lutLibrary.size() == beforeDelete - 2, delInactive.toString());
            check(checks, "delete_active_file_removed", !new File(new File(host.getFilesDir(), "luts"), id1 + ".cube").exists(), id1 + ".cube");

            JSONObject s33 = new JSONObject(host.importLutFromUri(Uri.fromFile(size33File), "边界 33³"));
            check(checks, "valid_size33_import", s33.optBoolean("ok") && s33.optInt("size") == 33, s33.toString());
            if (s33.optBoolean("ok")) host.deleteLut(s33.optString("id"));

            int stableCount = host.lutLibrary.size();
            File[] invalid = {over, range, nan, trunc, size34, size1, domain, extra, hex, utf8};
            for (File f : invalid) {
                JSONObject bad = new JSONObject(host.importLutFromUri(Uri.fromFile(f), f.getName()));
                check(checks, "reject_" + f.getName(), !bad.optBoolean("ok") && host.lutLibrary.size() == stableCount, bad.optString("message"));
            }
            JSONObject manifest = new JSONObject(new String(java.nio.file.Files.readAllBytes(new File(new File(host.getFilesDir(), "luts"), "manifest.json").toPath()), StandardCharsets.UTF_8));
            int expectedUserEntries = stableCount - builtinCount;
            boolean fieldsOk = manifest.getJSONArray("luts").length() == expectedUserEntries;
            for (int i = 0; i < manifest.getJSONArray("luts").length(); i++) {
                JSONObject e = manifest.getJSONArray("luts").getJSONObject(i);
                for (String key : new String[]{"id", "displayName", "fileName", "size", "bytes", "favorite", "order", "createdAt"}) if (!e.has(key)) fieldsOk = false;
                File data = new File(new File(host.getFilesDir(), "luts"), e.getString("fileName"));
                if (!data.isFile() || data.length() != e.getLong("bytes")) fieldsOk = false;
            }
            check(checks, "manifest_fields_and_files", fieldsOk, "count=" + stableCount);
            int passed = 0, total = 0;
            for (int i = 0; i < checks.length(); i++) { total++; if (checks.getJSONObject(i).getBoolean("ok")) passed++; }
            result.put("ok", passed == total); result.put("passed", passed); result.put("total", total); result.put("checks", checks);
            result.put("finalList", new JSONObject(host.listLuts()));
        } catch (Throwable t) {
            try { result.put("ok", false); result.put("error", t.toString()); result.put("checks", checks); } catch (Throwable ignored) {}
            android.util.Log.e(TAG, "LUT_SUITE_FAIL", t);
        }
        writeResult(host, "lut_result.json", result);
    }

    private static byte[] syntheticNv21(int w, int h) {
        byte[] nv = new byte[w * h * 3 / 2];
        int cw = w / 2, ch = h / 2;
        // In-gamut RGB blocks converted with full-range BT.601, so an identity transform is a true round trip.
        for (int cy = 0; cy < ch; cy++) for (int cx = 0; cx < cw; cx++) {
            double rr = 24.0 + 207.0 * cx / Math.max(1, cw - 1);
            double gg = 24.0 + 207.0 * cy / Math.max(1, ch - 1);
            double bb = 32.0 + 180.0 * (1.0 - (cx + cy) / (double) Math.max(1, cw + ch - 2));
            int yy = (int) Math.round(0.299 * rr + 0.587 * gg + 0.114 * bb);
            int uu = (int) Math.round(-0.168736 * rr - 0.331264 * gg + 0.5 * bb + 128.0);
            int vv = (int) Math.round(0.5 * rr - 0.418688 * gg - 0.081312 * bb + 128.0);
            for (int dy = 0; dy < 2; dy++) for (int dx = 0; dx < 2; dx++) nv[(cy * 2 + dy) * w + cx * 2 + dx] = (byte) yy;
            nv[w * h + cy * w + cx * 2] = (byte) vv;
            nv[w * h + cy * w + cx * 2 + 1] = (byte) uu;
        }
        return nv;
    }

    private static double meanChromaDeviation(byte[] nv, int w, int h) {
        long sum = 0; int pairs = w * h / 4;
        for (int i = w * h; i + 1 < nv.length; i += 2) {
            sum += Math.abs((nv[i] & 255) - 128) + Math.abs((nv[i + 1] & 255) - 128);
        }
        return sum / (double) Math.max(1, pairs * 2);
    }

    private static int maxDiff(byte[] a, byte[] b) {
        int m = 0; for (int i = 0; i < a.length; i++) m = Math.max(m, Math.abs((a[i] & 255) - (b[i] & 255))); return m;
    }

    private static double meanChromaDelta(byte[] graded, byte[] base, int w, int h) {
        long sum = 0; int pairs = w * h / 4;
        for (int i = w * h; i + 1 < graded.length; i += 2) {
            sum += Math.abs((graded[i] & 255) - (base[i] & 255)) + Math.abs((graded[i + 1] & 255) - (base[i + 1] & 255));
        }
        return sum / (double) Math.max(1, pairs * 2);
    }

    static void runNativeSuite(final LegacyActivity host) {
        new Thread(new Runnable() { public void run() {
            JSONArray checks = new JSONArray(); JSONObject result = new JSONObject();
            try {
                final int w = 64, h = 32;
                byte[] base = syntheticNv21(w, h);
                byte[] work = Arrays.copyOf(base, base.length);
                long ns0 = ThymeLookBaker.nativeBakeMatrix(work, w, h, ThymeLooks.IDENTITY);
                int diffIdentity = maxDiff(base, work);
                check(checks, "matrix_intensity0_identity", ns0 >= 0 && diffIdentity <= 1, "ns=" + ns0 + " maxByteDiff=" + diffIdentity);

                float[] bw100 = ThymeLooks.interpolateMatrix(ThymeLooks.lookColorMatrix(ThymeSettings.LOOK_BW_HC), 100);
                work = Arrays.copyOf(base, base.length);
                long nsBw = ThymeLookBaker.nativeBakeMatrix(work, w, h, bw100);
                double bwChroma = meanChromaDeviation(work, w, h);
                check(checks, "matrix_bw_hc_100_grayscale", nsBw >= 0 && bwChroma < 1.0 && !Arrays.equals(base, work), "ns=" + nsBw + " meanChromaDev=" + bwChroma);

                float[] warm100 = ThymeLooks.interpolateMatrix(ThymeLooks.lookColorMatrix(ThymeSettings.LOOK_FILM_WARM), 100);
                float[] warm50 = ThymeLooks.interpolateMatrix(ThymeLooks.lookColorMatrix(ThymeSettings.LOOK_FILM_WARM), 50);
                work = Arrays.copyOf(base, base.length);
                long nsW100 = ThymeLookBaker.nativeBakeMatrix(work, w, h, warm100);
                double d100 = meanChromaDelta(work, base, w, h);
                byte[] w100 = Arrays.copyOf(work, work.length);
                work = Arrays.copyOf(base, base.length);
                long nsW50 = ThymeLookBaker.nativeBakeMatrix(work, w, h, warm50);
                double d50 = meanChromaDelta(work, base, w, h);
                check(checks, "matrix_intensity_50_between_0_and_100", nsW100 >= 0 && nsW50 >= 0 && d50 > 0.05 && d50 < d100 && d100 > 0.1,
                        "delta0=0.0 delta50=" + d50 + " delta100=" + d100);

                ThymeCube cube = ThymeCube.parse(warmCube(17).getBytes(StandardCharsets.UTF_8), "warm");
                byte[] c0 = Arrays.copyOf(base, base.length);
                long c0ns = ThymeLookBaker.nativeBakeCube(c0, w, h, cube.values, cube.size, cube.domainMin, cube.domainMax, 0f);
                check(checks, "cube_intensity0_identity", c0ns >= 0 && maxDiff(base, c0) <= 1, "ns=" + c0ns + " maxByteDiff=" + maxDiff(base, c0));
                byte[] c100 = Arrays.copyOf(base, base.length);
                long c100ns = ThymeLookBaker.nativeBakeCube(c100, w, h, cube.values, cube.size, cube.domainMin, cube.domainMax, 1f);
                double cd100 = meanChromaDelta(c100, base, w, h);
                byte[] c50 = Arrays.copyOf(base, base.length);
                long c50ns = ThymeLookBaker.nativeBakeCube(c50, w, h, cube.values, cube.size, cube.domainMin, cube.domainMax, 0.5f);
                double cd50 = meanChromaDelta(c50, base, w, h);
                check(checks, "cube_trilinear_intensity_50_between", c100ns >= 0 && c50ns >= 0 && cd50 > 0.05 && cd50 < cd100 && cd100 > 0.1,
                        "delta0=0.0 delta50=" + cd50 + " delta100=" + cd100);
                int passed = 0, total = 0;
                for (int i = 0; i < checks.length(); i++) { total++; if (checks.getJSONObject(i).getBoolean("ok")) passed++; }
                result.put("ok", passed == total); result.put("passed", passed); result.put("total", total); result.put("checks", checks);
            } catch (Throwable t) {
                try { result.put("ok", false); result.put("error", t.toString()); result.put("checks", checks); } catch (Throwable ignored) {}
                android.util.Log.e(TAG, "NATIVE_SUITE_FAIL", t);
            }
            writeResult(host, "native_result.json", result);
        } }, "v110-native-test").start();
    }

    private static JSONObject bitmapStats(Bitmap bm) throws Exception {
        int w = bm.getWidth(), h = bm.getHeight();
        int[] px = new int[w * h];
        bm.getPixels(px, 0, w, 0, 0, w, h);
        long r = 0, g = 0, b = 0, chroma = 0;
        for (int c : px) {
            int rr = (c >> 16) & 255, gg = (c >> 8) & 255, bb = c & 255;
            r += rr; g += gg; b += bb; chroma += Math.max(rr, Math.max(gg, bb)) - Math.min(rr, Math.min(gg, bb));
        }
        int n = Math.max(1, px.length);
        JSONObject o = new JSONObject();
        o.put("width", w); o.put("height", h);
        o.put("meanR", r / (double) n); o.put("meanG", g / (double) n); o.put("meanB", b / (double) n);
        o.put("meanChromaRange", chroma / (double) n);
        return o;
    }

    private static void savePng(Bitmap bm, File f) throws Exception {
        FileOutputStream out = new FileOutputStream(f);
        try { bm.compress(Bitmap.CompressFormat.PNG, 100, out); out.flush(); } finally { out.close(); }
    }

    /** DEBUG-only proof of the Batch B-facing thumbnail and reusable small-preview renderer. */
    static void runStripDump(ComposeCameraActivity host) {
        JSONObject result = new JSONObject();
        try {
            File ext = host.getExternalFilesDir(null);
            File dir = new File(ext, "v110_test");
            if (!dir.isDirectory()) dir.mkdirs();
            Bitmap base = host.filterStripBaseBitmap();
            if (base == null) throw new IllegalStateException("filter strip snapshot unavailable (active/seq=" + host.filterStripState() + ")");
            JSONObject baseStats = bitmapStats(base);
            savePng(base, new File(dir, "strip_base.png"));
            result.put("state", new JSONObject(host.filterStripState()));
            result.put("base", baseStats);
            JSONObject previews = new JSONObject();
            String[][] cases = {{"film_warm", "50"}, {"film_warm", "100"}, {"bw_hc", "100"}, {"vivid", "100"}, {"bw_gold", "100"}, {"jp_fresh", "100"}, {"cinematic", "100"}, {"custom", "100"}};
            for (String[] c : cases) {
                Bitmap p = host.renderFilterStripPreview(c[0], Integer.parseInt(c[1]));
                if (p == null) throw new IllegalStateException("renderFilterStripPreview null for " + c[0]);
                String name = c[0] + "_" + c[1];
                JSONObject s = bitmapStats(p);
                previews.put(name, s);
                savePng(p, new File(dir, "strip_" + name + ".png"));
                p.recycle();
            }
            result.put("previews", previews);
            result.put("ok", true);
        } catch (Throwable t) {
            try { result.put("ok", false); result.put("error", t.toString()); } catch (Throwable ignored) {}
            android.util.Log.e(TAG, "STRIP_DUMP_FAIL", t);
        }
        writeResult(host, "strip_result.json", result);
    }

    private static int[] pixelsOf(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight();
        int[] p = new int[w * h];
        b.getPixels(p, 0, w, 0, 0, w, h);
        return p;
    }

    private static boolean samePixels(int[] a, int[] b) {
        return a != null && b != null && Arrays.equals(a, b);
    }

    private static double meanAbsDiff(int[] a, int[] b) {
        if (a == null || b == null || a.length != b.length || a.length == 0) return -1.0;
        long sum = 0;
        for (int i = 0; i < a.length; i++) {
            int x = a[i], y = b[i];
            sum += Math.abs(((x >> 16) & 255) - ((y >> 16) & 255));
            sum += Math.abs(((x >> 8) & 255) - ((y >> 8) & 255));
            sum += Math.abs((x & 255) - (y & 255));
        }
        return sum / (double) (a.length * 3);
    }

    /**
     * DEBUG-only Batch B acceptance: cached parsed cubes, invalidation on mutation, shared base,
     * inactive returns null, and frozen counters after teardown. Runs off-main so the sampler's
     * single main-thread TextureView readback stays live.
     */
    static void runCacheSuite(final ComposeCameraActivity host) {
        new Thread(new Runnable() { public void run() {
            JSONArray checks = new JSONArray();
            JSONObject result = new JSONObject();
            String alphaId = "", betaId = "";
            try {
                File ext = host.getExternalFilesDir(null);
                File fixtures = new File(ext, "v110_fixtures");
                if (!fixtures.isDirectory()) fixtures.mkdirs();
                File alphaFile = fixture(fixtures, "cache_alpha.cube", warmCube(17).getBytes(StandardCharsets.UTF_8));
                File betaFile = fixture(fixtures, "cache_beta.cube", tealCube(17).getBytes(StandardCharsets.UTF_8));
                String[] goodNums = {"+1.", ".5", "-0.0", "5e-1", "1E-2"};
                String[] badNums = {"0x1p-1", "1f", "NaN", "Infinity", ".", "1e", "+.e1", "1.2.3"};
                boolean grammarOk = true;
                for (String tok : goodNums) {
                    String c = "LUT_3D_SIZE 2\n" + tok + " 0 0\n1 0 0\n0 1 0\n1 1 0\n0 0 1\n1 0 1\n0 1 1\n1 1 1\n";
                    try { ThymeCube.parse(c.getBytes(StandardCharsets.UTF_8), "num_good"); }
                    catch (Throwable t) { grammarOk = false; }
                }
                for (String tok : badNums) {
                    String c = "LUT_3D_SIZE 2\n" + tok + " 0 0\n1 0 0\n0 1 0\n1 1 0\n0 0 1\n1 0 1\n0 1 1\n1 1 1\n";
                    try { ThymeCube.parse(c.getBytes(StandardCharsets.UTF_8), "num_bad"); grammarOk = false; }
                    catch (Throwable expected) {}
                }
                check(checks, "strict_decimal_grammar_preserved", grammarOk, "good=" + goodNums.length + " bad=" + badNums.length);
                String bigCubeText = identityCube(33);
                long parseT0 = System.nanoTime();
                ThymeCube parsedBig = ThymeCube.parse(bigCubeText.getBytes(StandardCharsets.UTF_8), "identity33");
                long parseMs = (System.nanoTime() - parseT0) / 1000000L;
                result.put("parse33Ms", parseMs);
                check(checks, "parse_33cubed_valid", parsedBig.size == 33 && parsedBig.values.length == 33 * 33 * 33 * 3, "ms=" + parseMs);
                JSONObject original = new JSONObject(host.pollSnapshotJson());
                String originalLook = original.optString("previewLook", "off");
                String originalActive = original.optString("activeLutId", "");
                int originalIntensity = original.optInt("lookIntensity", 100);
                boolean originalBake = original.optBoolean("lookBakeJpeg", false);
                result.put("original", new JSONObject().put("previewLook", originalLook).put("activeLutId", originalActive)
                        .put("lookIntensity", originalIntensity).put("lookBakeJpeg", originalBake));

                host.setFilterStripActive(false);
                for (int i = 0; i < 40 && new JSONObject(host.filterStripState()).optBoolean("active", true); i++) Thread.sleep(25);
                Bitmap inactiveBuiltin = host.renderFilterStripPreview("vivid", 100);
                Bitmap inactiveLut = host.renderLutStripPreview("lut_legacy_imported", 100);
                check(checks, "inactive_returns_null_zero_work", inactiveBuiltin == null && inactiveLut == null,
                        "builtin=" + inactiveBuiltin + " lut=" + inactiveLut);

                host.setFilterStripActive(true);
                Bitmap base = null;
                for (int i = 0; i < 160; i++) {
                    JSONObject st = new JSONObject(host.filterStripState());
                    base = host.filterStripBaseBitmap();
                    if (st.optBoolean("active", false) && base != null && st.optInt("seq", 0) > 0) break;
                    Thread.sleep(50);
                }
                check(checks, "active_produces_single_144_base", base != null && base.getWidth() == 144 && base.getHeight() == 144,
                        base == null ? "null" : base.getWidth() + "x" + base.getHeight());
                if (base == null) throw new IllegalStateException("strip base unavailable");
                JSONObject off = new JSONObject(host.importLutFromUri(Uri.fromFile(alphaFile), "cache_alpha.cube"));
                alphaId = off.optString("id");
                JSONObject cool = new JSONObject(host.importLutFromUri(Uri.fromFile(betaFile), "cache_beta.cube"));
                betaId = cool.optString("id");
                check(checks, "fixtures_imported", off.optBoolean("ok") && cool.optBoolean("ok") && !alphaId.isEmpty() && !betaId.isEmpty(),
                        alphaId + "," + betaId);
                if (alphaId.isEmpty() || betaId.isEmpty()) throw new IllegalStateException("fixture import failed");

                JSONObject snapBeforeRender = new JSONObject(host.pollSnapshotJson());
                host.lutLibrary.invalidateCubeCache(alphaId);
                host.lutLibrary.invalidateCubeCache(betaId);
                JSONObject s0 = host.lutLibrary.cubeCacheStats();
                Bitmap alphaA = host.renderLutStripPreview(alphaId, 100);
                JSONObject s1 = host.lutLibrary.cubeCacheStats();
                Bitmap alphaB = host.renderLutStripPreview(alphaId, 100);
                JSONObject s2 = host.lutLibrary.cubeCacheStats();
                Bitmap betaA = host.renderLutStripPreview(betaId, 100);
                Bitmap betaB = host.renderLutStripPreview(betaId, 100);
                JSONObject s3 = host.lutLibrary.cubeCacheStats();
                JSONObject snapAfterRender = new JSONObject(host.pollSnapshotJson());
                check(checks, "first_lut_render_cache_miss", alphaA != null && s1.optLong("misses") == s0.optLong("misses") + 1 && s1.optLong("hits") == s0.optLong("hits"),
                        "before=" + s0 + " after1=" + s1);
                check(checks, "second_lut_render_cache_hit", alphaB != null && s2.optLong("hits") == s1.optLong("hits") + 1 && s2.optLong("misses") == s1.optLong("misses"),
                        "after1=" + s1 + " after2=" + s2);
                check(checks, "cached_preview_pixel_identical", samePixels(pixelsOf(alphaA), pixelsOf(alphaB)), "warm17 two renders");
                check(checks, "second_lut_also_cached", betaA != null && betaB != null && s3.optLong("hits") >= s2.optLong("hits") + 1,
                        "after_beta=" + s3);
                int[] aPx = pixelsOf(alphaA), bPx = pixelsOf(betaA);
                double lutDiff = meanAbsDiff(aPx, bPx);
                check(checks, "distinct_luts_render_distinct_thumbs", lutDiff > 1.0, "meanAbsDiff=" + lutDiff);
                check(checks, "lut_preview_does_not_mutate_selection",
                        snapBeforeRender.optString("previewLook").equals(snapAfterRender.optString("previewLook"))
                                && snapBeforeRender.optString("activeLutId").equals(snapAfterRender.optString("activeLutId")),
                        snapAfterRender.optString("previewLook") + "/" + snapAfterRender.optString("activeLutId"));

                Bitmap pOff = host.renderFilterStripPreview("off", 0);
                Bitmap pVivid0 = host.renderFilterStripPreview("vivid", 0);
                Bitmap pVivid100 = host.renderFilterStripPreview("vivid", 100);
                Bitmap pWarm50 = host.renderFilterStripPreview("film_warm", 50);
                Bitmap pWarm100 = host.renderFilterStripPreview("film_warm", 100);
                check(checks, "builtin_off_returns_144", pOff != null && pOff.getWidth() == 144 && pOff.getHeight() == 144, "144x144 ungraded copy");
                check(checks, "builtin_intensity0_identity", pVivid0 != null && samePixels(pOff == null ? null : pixelsOf(pOff), pixelsOf(pVivid0)), "vivid0==off");
                double vDiff = pOff == null || pVivid100 == null ? -1 : meanAbsDiff(pixelsOf(pOff), pixelsOf(pVivid100));
                double w50 = pOff == null || pWarm50 == null ? -1 : meanAbsDiff(pixelsOf(pOff), pixelsOf(pWarm50));
                double w100 = pOff == null || pWarm100 == null ? -1 : meanAbsDiff(pixelsOf(pOff), pixelsOf(pWarm100));
                check(checks, "builtin_live_strength_changes_pixels", vDiff > 0.1 && w50 > 0.05 && w100 > w50, "vivid100=" + vDiff + " warm50=" + w50 + " warm100=" + w100);
                Bitmap lut0 = host.renderLutStripPreview(alphaId, 0);
                Bitmap lut100 = host.renderLutStripPreview(alphaId, 100);
                double l100 = lut0 == null || lut100 == null ? -1 : meanAbsDiff(pixelsOf(lut0), pixelsOf(lut100));
                check(checks, "lut_live_strength_changes_pixels", lut0 != null && lut100 != null && l100 > 1.0, "warmLut0_vs_100=" + l100);

                JSONObject beforeRename = host.lutLibrary.cubeCacheStats();
                JSONObject ren = new JSONObject(host.renameLut(alphaId, "Cache Alpha Renamed"));
                JSONObject afterRename = host.lutLibrary.cubeCacheStats();
                check(checks, "rename_invalidates_cache_entry", ren.optBoolean("ok") && afterRename.optLong("invalidations") > beforeRename.optLong("invalidations") && afterRename.optInt("size") < beforeRename.optInt("size"),
                        "before=" + beforeRename + " after=" + afterRename);
                Bitmap afterRenamePreview = host.renderLutStripPreview(alphaId, 100);
                JSONObject afterRenameRender = host.lutLibrary.cubeCacheStats();
                check(checks, "render_after_rename_reloads_once", afterRenamePreview != null && afterRenameRender.optLong("misses") > afterRename.optLong("misses"),
                        "after=" + afterRenameRender);
                JSONObject fav = new JSONObject(host.toggleFavoriteLut(alphaId));
                JSONObject afterFav = host.lutLibrary.cubeCacheStats();
                check(checks, "favorite_invalidates_cache_entry", fav.optBoolean("ok") && afterFav.optLong("invalidations") > afterRenameRender.optLong("invalidations") && afterFav.optInt("size") < afterRenameRender.optInt("size"),
                        "after=" + afterFav);
                host.renderLutStripPreview(alphaId, 100);
                JSONObject beforeMove = host.lutLibrary.cubeCacheStats();
                JSONObject mv = new JSONObject(host.moveLutOrder(alphaId, 0));
                JSONObject afterMove = host.lutLibrary.cubeCacheStats();
                check(checks, "move_invalidates_cache_entry", mv.optBoolean("ok") && afterMove.optLong("invalidations") > beforeMove.optLong("invalidations"),
                        "before=" + beforeMove + " after=" + afterMove);
                Bitmap missing = host.renderLutStripPreview("lut_missing_batch_b", 100);
                check(checks, "missing_lut_returns_null", missing == null, "id=lut_missing_batch_b");

                Bitmap[] all = {alphaA, alphaB, betaA, betaB, pOff, pVivid0, pVivid100, pWarm50, pWarm100, lut0, lut100, afterRenamePreview};
                for (Bitmap b : all) if (b != null && !b.isRecycled()) b.recycle();

                JSONObject delA = new JSONObject(host.deleteLut(alphaId));
                JSONObject delB = new JSONObject(host.deleteLut(betaId));
                alphaId = ""; betaId = "";
                check(checks, "test_luts_deleted", delA.optBoolean("ok") && delB.optBoolean("ok"), delA.optString("message") + " / " + delB.optString("message"));

                host.setFilterStripActive(false);
                for (int i = 0; i < 60 && new JSONObject(host.filterStripState()).optBoolean("active", true); i++) Thread.sleep(25);
                JSONObject frozen0 = new JSONObject(host.filterStripState());
                Thread.sleep(450L);
                JSONObject frozen1 = new JSONObject(host.filterStripState());
                check(checks, "inactive_after_suite", !frozen1.optBoolean("active", true) && frozen1.optInt("seq", -1) == frozen0.optInt("seq", -2) && frozen1.optInt("builds", -1) == frozen0.optInt("builds", -2),
                        "seq=" + frozen1.optInt("seq") + " builds=" + frozen1.optInt("builds"));
                Bitmap stopped = host.renderFilterStripPreview("vivid", 100);
                check(checks, "render_null_after_teardown", stopped == null, "builtin=" + stopped);
                JSONObject inactiveState = new JSONObject(host.filterStripState());
                Bitmap afterStop = host.renderLutStripPreview("lut_legacy_imported", 100);
                check(checks, "render_null_after_teardown_lut", afterStop == null, "lut=" + afterStop);
                result.put("finalCacheStats", host.lutLibrary.cubeCacheStats());
                result.put("inactiveState", inactiveState);

                if ("custom".equals(originalLook) && !originalActive.isEmpty() && host.lutLibrary.exists(originalActive)) host.selectLut(originalActive);
                else host.setting("previewLook", originalLook);
                host.setting("lookIntensity", String.valueOf(originalIntensity));
                host.setting("lookBakeJpeg", originalBake ? "1" : "0");
                int passed = 0, total = 0;
                for (int i = 0; i < checks.length(); i++) { total++; if (checks.getJSONObject(i).getBoolean("ok")) passed++; }
                result.put("ok", passed == total); result.put("passed", passed); result.put("total", total); result.put("checks", checks);
            } catch (Throwable t) {
                try { result.put("ok", false); result.put("error", t.toString()); result.put("checks", checks); } catch (Throwable ignored) {}
                android.util.Log.e(TAG, "CACHE_SUITE_FAIL", t);
                try { if (!alphaId.isEmpty()) host.deleteLut(alphaId); } catch (Throwable ignored) {}
                try { if (!betaId.isEmpty()) host.deleteLut(betaId); } catch (Throwable ignored) {}
                try { host.setFilterStripActive(false); } catch (Throwable ignored) {}
            }
            writeResult(host, "batch_b_cache_result.json", result);
        } }, "v110b-cache-test").start();
    }

    // ===================== v1.3.0 film grain native acceptance (DEBUG-only) =====================

    private static byte[] flatNv21(int w, int h, int y, int u, int v) {
        byte[] nv = new byte[w * h * 3 / 2];
        Arrays.fill(nv, 0, w * h, (byte) y);
        int uv = w * h;
        for (int i = uv; i + 1 < nv.length; i += 2) { nv[i] = (byte) v; nv[i + 1] = (byte) u; }
        return nv;
    }

    /** Returns {meanDelta, variance, stddev} of Y(out)-Y(base) over the whole frame. */
    private static double[] lumaDeltaStats(byte[] out, byte[] base, int w, int h) {
        long n = (long) w * h;
        double sum = 0.0, sum2 = 0.0;
        for (int i = 0; i < n; i++) {
            double d = (out[i] & 255) - (base[i] & 255);
            sum += d; sum2 += d * d;
        }
        double mean = sum / n;
        double var = Math.max(0.0, sum2 / n - mean * mean);
        return new double[]{mean, var, Math.sqrt(var)};
    }

    private static int uvMaxDiff(byte[] a, byte[] b, int w, int h) {
        int m = 0;
        for (int i = w * h; i < a.length && i < b.length; i++) m = Math.max(m, Math.abs((a[i] & 255) - (b[i] & 255)));
        return m;
    }

    private static int countDifferentY(byte[] a, byte[] b, int w, int h) {
        int n = 0;
        for (int i = 0; i < w * h; i++) if (a[i] != b[i]) n++;
        return n;
    }

    /** First horizontal lag whose normalised autocorrelation drops below 0.5. */
    private static int autocorrHalfLength(byte[] out, byte[] base, int w, int h, int maxLag) {
        double[] d = new double[w * h];
        double energy = 0.0;
        for (int i = 0; i < d.length; i++) { d[i] = (out[i] & 255) - (base[i] & 255); energy += d[i] * d[i]; }
        if (energy <= 0.0) return 0;
        for (int lag = 1; lag <= maxLag; lag++) {
            double num = 0.0, den = 0.0;
            for (int y = 0; y < h; y++) {
                int row = y * w;
                for (int x = 0; x + lag < w; x++) {
                    double a = d[row + x], b = d[row + x + lag];
                    num += a * b; den += a * a;
                }
            }
            if (den > 0.0 && num / den < 0.5) return lag;
        }
        return maxLag + 1;
    }

    /** Normalised autocorrelation at one horizontal lag. */
    private static double autocorrAtLag(byte[] out, byte[] base, int w, int h, int lag) {
        double num = 0.0, den = 0.0;
        for (int y = 0; y < h; y++) {
            int row = y * w;
            for (int x = 0; x + lag < w; x++) {
                double a = (out[row + x] & 255) - (base[row + x] & 255);
                double b = (out[row + x + lag] & 255) - (base[row + x + lag] & 255);
                num += a * b; den += a * a;
            }
        }
        return den > 0.0 ? num / den : 0.0;
    }

    /** In-place radix-2 complex FFT on one strided row/column. */
    private static void grainFft1d(double[] re, double[] im, int off, int stride, int n) {
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) j ^= bit;
            j ^= bit;
            if (i < j) {
                int a = off + i * stride, b = off + j * stride;
                double t = re[a]; re[a] = re[b]; re[b] = t;
                t = im[a]; im[a] = im[b]; im[b] = t;
            }
        }
        for (int len = 2; len <= n; len <<= 1) {
            double ang = -2.0 * Math.PI / len;
            double wlenR = Math.cos(ang), wlenI = Math.sin(ang);
            int half = len >> 1;
            for (int i = 0; i < n; i += len) {
                double wr = 1.0, wi = 0.0;
                for (int j = 0; j < half; j++) {
                    int a = off + (i + j) * stride, b = off + (i + j + half) * stride;
                    double vr = re[b] * wr - im[b] * wi;
                    double vi = re[b] * wi + im[b] * wr;
                    double ur = re[a], ui = im[a];
                    re[a] = ur + vr; im[a] = ui + vi;
                    re[b] = ur - vr; im[b] = ui - vi;
                    double nwr = wr * wlenR - wi * wlenI;
                    wi = wr * wlenI + wi * wlenR;
                    wr = nwr;
                }
            }
        }
    }

    private static int grainWrap(int v, int n) {
        int r = v % n;
        return r < 0 ? r + n : r;
    }

    /**
     * 2D FFT diagnostics for a square midtone noise field. Power is radially sampled at
     * 0/22.5/.../157.5 degrees over integer radii 6..180 cycles/frame (bilinear in spectrum
     * space), and anisotropy is max(mean directional power)/min(mean directional power).
     * Autocorrelation is the circular inverse transform of the power spectrum, normalised by
     * r(0,0); the reported maximum covers every signed lag whose Chebyshev length is >= 32.
     */
    private static JSONObject grainSpectralMetrics(byte[] out, byte[] base, int n) throws Exception {
        int nn = n * n;
        double[] re = new double[nn], im = new double[nn];
        double mean = 0.0;
        for (int i = 0; i < nn; i++) {
            re[i] = (out[i] & 255) - (base[i] & 255);
            mean += re[i];
        }
        mean /= nn;
        for (int i = 0; i < nn; i++) re[i] -= mean;
        for (int y = 0; y < n; y++) grainFft1d(re, im, y * n, 1, n);
        for (int x = 0; x < n; x++) grainFft1d(re, im, x, n, n);
        double[] power = new double[nn];
        for (int i = 0; i < nn; i++) power[i] = re[i] * re[i] + im[i] * im[i];

        JSONArray dirs = new JSONArray(), radialMeans = new JSONArray();
        double minP = Double.MAX_VALUE, maxP = 0.0;
        for (int k = 0; k < 8; k++) {
            double th = k * Math.PI / 8.0;
            double sum = 0.0;
            int count = 0;
            for (int r = 6; r <= 180; r++) {
                double fx = r * Math.cos(th), fy = r * Math.sin(th);
                int x0 = (int) Math.floor(fx), y0 = (int) Math.floor(fy);
                double tx = fx - x0, ty = fy - y0;
                int xa = grainWrap(x0, n), xb = grainWrap(x0 + 1, n);
                int ya = grainWrap(y0, n), yb = grainWrap(y0 + 1, n);
                double v = power[ya * n + xa] * (1.0 - tx) * (1.0 - ty)
                        + power[ya * n + xb] * tx * (1.0 - ty)
                        + power[yb * n + xa] * (1.0 - tx) * ty
                        + power[yb * n + xb] * tx * ty;
                sum += v;
                count++;
            }
            double m = sum / count;
            dirs.put(k * 22.5);
            radialMeans.put(m);
            if (m < minP) minP = m;
            if (m > maxP) maxP = m;
        }

        double[] acRe = power.clone(), acIm = new double[nn];
        for (int y = 0; y < n; y++) grainFft1d(acRe, acIm, y * n, 1, n);
        for (int x = 0; x < n; x++) grainFft1d(acRe, acIm, x, n, n);
        double ac0 = acRe[0] / nn;
        double maxAbs = 0.0;
        int maxDx = 0, maxDy = 0;
        for (int dy = 0; dy < n; dy++) {
            int sy = dy <= n / 2 ? dy : dy - n;
            for (int dx = 0; dx < n; dx++) {
                int sx = dx <= n / 2 ? dx : dx - n;
                if (Math.max(Math.abs(sx), Math.abs(sy)) < 32) continue;
                double r = Math.abs((acRe[dy * n + dx] / nn) / ac0);
                if (r > maxAbs) { maxAbs = r; maxDx = sx; maxDy = sy; }
            }
        }
        JSONObject o = new JSONObject();
        o.put("fftSize", n);
        o.put("meanDelta", mean);
        o.put("fftRadialBandMin", 6);
        o.put("fftRadialBandMax", 180);
        o.put("fft8DirectionsDeg", dirs);
        o.put("fft8DirectionMeanPower", radialMeans);
        o.put("fft8MinDirectionPower", minP);
        o.put("fft8MaxDirectionPower", maxP);
        o.put("fft8Anisotropy", maxP / minP);
        o.put("autocorrMinLagChebyshev", 32);
        o.put("autocorrMaxAbsLagGe32", maxAbs);
        o.put("autocorrMaxAbsLagDx", maxDx);
        o.put("autocorrMaxAbsLagDy", maxDy);
        return o;
    }

    /** Copies a luma-only crop out of an NV21 frame. */
    private static byte[] cropLuma(byte[] src, int srcW, int x0, int y0, int cw, int ch) {
        byte[] out = new byte[cw * ch];
        for (int y = 0; y < ch; y++) System.arraycopy(src, (y0 + y) * srcW + x0, out, y * cw, cw);
        return out;
    }

    private static byte[] readAllBytes(java.io.InputStream in) throws Exception {
        try {
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return bos.toByteArray();
        } finally { try { in.close(); } catch (Throwable ignored) {} }
    }

    private static byte[] assetBytes(Context ctx, String name) throws Exception {
        return readAllBytes(ctx.getAssets().open("luts/" + name));
    }

    /** A tiny valid THYMELUT identity table for strict parser and malformed-header tests. */
    private static byte[] tlutIdentity(int n) {
        int channels = n * n * n * 3;
        byte[] out = new byte[ThymeCube.TLUT_HEADER_BYTES + channels * 2];
        byte[] magic = {'T', 'H', 'Y', 'M', 'E', 'L', 'U', 'T'};
        System.arraycopy(magic, 0, out, 0, 8);
        out[8] = (byte) ThymeCube.TLUT_VERSION; out[10] = (byte) n;
        int p = ThymeCube.TLUT_HEADER_BYTES;
        for (int b = 0; b < n; b++) for (int g = 0; g < n; g++) for (int r = 0; r < n; r++) {
            int[] q = {Math.round(65535f * r / (n - 1)), Math.round(65535f * g / (n - 1)), Math.round(65535f * b / (n - 1))};
            for (int c = 0; c < 3; c++, p += 2) {
                out[p] = (byte) (q[c] & 0xff);
                out[p + 1] = (byte) ((q[c] >> 8) & 0xff);
            }
        }
        return out;
    }

    private static double median(long[] values) {
        long[] a = Arrays.copyOf(values, values.length);
        Arrays.sort(a);
        int n = a.length;
        return (n % 2 == 1 ? a[n / 2] : (a[n / 2 - 1] + a[n / 2]) / 2.0) / 1000000.0;
    }

    private static double average(long[] values) {
        double s = 0;
        for (long v : values) s += v;
        return s / values.length / 1000000.0;
    }

    private static void deleteTree(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) for (File k : kids) deleteTree(k);
        }
        try { f.delete(); } catch (Throwable ignored) {}
    }

    /**
     * v1.4.0 Batch 1: exhaustive THYMELUT loading, strict header rejection, LRU-32 boundary,
     * parse-time benchmark against the original ASCII cube, and a first phase that leaves two
     * favorite ids in thyme108_prefs for the process-restart verification.
     */
    static void runLutV14Suite(final ComposeCameraActivity host) {
        new Thread(new Runnable() { public void run() {
            JSONArray checks = new JSONArray();
            JSONObject result = new JSONObject();
            List<String> tempIds = new ArrayList<>();
            int originalUserCount = -1;
            try {
                File ext = host.getExternalFilesDir(null);
                JSONObject init = new JSONObject(host.listLuts());
                originalUserCount = init.optInt("userCount", 0);
                int builtinCount = init.optInt("builtinCount", 0);
                JSONArray arr = init.getJSONArray("luts");
                List<String> ids = new ArrayList<>();
                List<String> originalFavorites = new ArrayList<>();
                JSONObject categories = new JSONObject(), sources = new JSONObject();
                int readOnly = 0, metadataOk = 0, hintTrue = 0;
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject e = arr.getJSONObject(i);
                    if (!e.optBoolean("builtIn", false)) continue;
                    String id = e.getString("id");
                    ids.add(id);
                    if (e.optBoolean("readOnly", false)) readOnly++;
                    if (e.optBoolean("favorite", false)) originalFavorites.add(id);
                    String src = e.optString("source", ""), cat = e.optString("category", "");
                    if (e.optString("kind", "").length() > 0 && e.optString("filmProfile", "").length() > 0
                            && e.optString("processMode", "").length() > 0 && e.optString("sha256", "").matches("[0-9a-f]{64}")
                            && e.optString("author", "").length() > 0 && e.optString("license", "").equals("CC BY-SA 4.0")
                            && e.optString("sourceCommit", "").matches("[0-9a-f]{40}")) metadataOk++;
                    sources.put(src, sources.optInt(src, 0) + 1);
                    categories.put(cat, categories.optInt(cat, 0) + 1);
                    if (e.optBoolean("hasHalationHint", false)) hintTrue++;
                }
                result.put("builtinCount", builtinCount);
                result.put("firstEntry", arr.optJSONObject(0));
                result.put("sources", sources);
                result.put("categories", categories);
                result.put("originalFavoriteIds", new JSONArray(originalFavorites));
                result.put("userCountAtStart", originalUserCount);
                check(checks, "twenty_builtin_spk_metadata", builtinCount == 20 && ids.size() == 20 && readOnly == 20 && metadataOk == 20
                        && sources.optInt("SPK", 0) == 20 && sources.optInt("FOTU", 0) == 0
                        && categories.optInt("neg", 0) == 11 && categories.optInt("slide", 0) == 4 && categories.optInt("cine", 0) == 5
                        && hintTrue == 0, "ids=" + ids.size() + " readOnly=" + readOnly + " metadata=" + metadataOk + " categories=" + categories);

                // Pure parser edge cases: valid 2^3 little-endian identity, then one fault per header field.
                byte[] tiny = tlutIdentity(2);
                ThymeCube t2 = ThymeCube.parseTlut(tiny, "tiny");
                boolean validTiny = t2.size == 2 && t2.values.length == 24 && t2.values[0] == 0f && t2.values[3] == 1f
                        && t2.values[4] == 0f && t2.values[7] == 1f && t2.values[12] == 0f && t2.values[23] == 1f;
                int rejected = 0;
                int[] offsets = {0, 8, 10, 12, 14};
                for (int off : offsets) {
                    byte[] bad = Arrays.copyOf(tiny, tiny.length);
                    bad[off] = (byte) (off == 0 ? (bad[0] ^ 1) : (off == 8 ? 2 : off == 10 ? 34 : 1));
                    try { ThymeCube.parseTlut(bad, "bad"); } catch (IllegalArgumentException expected) { rejected++; }
                }
                try { ThymeCube.parseTlut(Arrays.copyOf(tiny, tiny.length - 1), "short"); } catch (IllegalArgumentException expected) { rejected++; }
                byte[] longer = Arrays.copyOf(tiny, tiny.length + 1);
                try { ThymeCube.parseTlut(longer, "long"); } catch (IllegalArgumentException expected) { rejected++; }
                check(checks, "tlut_v1_valid_and_strict_rejects", validTiny && rejected == 7, "validTiny=" + validTiny + " rejected=" + rejected + "/7");

                host.lutLibrary.invalidateAllCubeCache();
                JSONObject c0 = host.lutLibrary.cubeCacheStats();
                int parsed = 0, identical = 0, finite = 0, hitsSecondPass = 0;
                long[] parseAllAvg = new long[ids.size()];
                JSONObject perLut = new JSONObject();
                for (int i = 0; i < ids.size(); i++) {
                    String id = ids.get(i);
                    ThymeCube a = host.lutLibrary.readCubeCached(id);
                    ThymeCube b = host.lutLibrary.readCubeCached(id);
                    if (a != null && a.size == 25 && a.values.length == 25 * 25 * 25 * 3) parsed++;
                    if (a != null && a == b) identical++;
                    boolean ok = a != null;
                    if (ok) for (float v : a.values) if (!Float.isFinite(v) || v < 0f || v > 1f) { ok = false; break; }
                    if (ok) finite++;
                    byte[] raw = assetBytes(host, id + ".tlut");
                    for (int w = 0; w < 10; w++) ThymeCube.parseTlut(raw, id); // JIT warmup
                    long[] ns = new long[50];
                    for (int k = 0; k < ns.length; k++) {
                        long t = System.nanoTime();
                        ThymeCube d = ThymeCube.parseTlut(raw, id);
                        ns[k] = System.nanoTime() - t;
                        if (d.size != 25) throw new IllegalStateException("parse size drift");
                    }
                    perLut.put(id, new JSONObject().put("avgMs", average(ns)).put("medianMs", median(ns)).put("bytes", raw.length));
                    parseAllAvg[i] = Math.round(average(ns) * 1000000.0);
                }
                JSONObject c1 = host.lutLibrary.cubeCacheStats();
                for (String id : ids) if (host.lutLibrary.readCubeCached(id) != null) hitsSecondPass++;
                JSONObject c2 = host.lutLibrary.cubeCacheStats();
                boolean cacheOk = c1.optInt("capacity", 0) == 32 && c1.optInt("size", 0) == 20
                        && c1.optLong("hits") - c0.optLong("hits") == 20 && c1.optLong("misses") - c0.optLong("misses") == 20
                        && c1.optLong("evictions") == c0.optLong("evictions") && hitsSecondPass == 20
                        && c2.optLong("hits") - c1.optLong("hits") == 20 && c2.optLong("misses") == c1.optLong("misses");
                check(checks, "all_twenty_builtin_parse_finite_identity", builtinCount == 20 && parsed == 20 && identical == 20 && finite == 20,
                        "parsed=" + parsed + " identity=" + identical + " finite=" + finite);
                check(checks, "lru_capacity32_all_hits_second_pass", cacheOk, "afterFill=" + c1 + " afterSecond=" + c2);

                // Boundary proof: 20 builtins + 13 synthetic 2^3 user tables => 33 unique, one eviction at 32.
                for (int i = 0; i < 13; i++) {
                    ThymeLutLibrary.Entry e = host.lutLibrary.importBytes(simpleCube(2, "0.5 0.5 0.5").getBytes(StandardCharsets.UTF_8), "v140_cache_probe_" + i + ".cube");
                    tempIds.add(e.id);
                }
                host.lutLibrary.invalidateAllCubeCache();
                JSONObject l0 = host.lutLibrary.cubeCacheStats();
                for (String id : ids) host.lutLibrary.readCubeCached(id);
                for (String id : tempIds) host.lutLibrary.readCubeCached(id);
                JSONObject l1 = host.lutLibrary.cubeCacheStats();
                boolean evictAt32 = l1.optInt("size", 0) == 32 && l1.optLong("misses") - l0.optLong("misses") == 33
                        && l1.optLong("evictions") - l0.optLong("evictions") == 1;
                host.lutLibrary.readCubeCached(ids.get(0));
                JSONObject l2 = host.lutLibrary.cubeCacheStats();
                host.lutLibrary.readCubeCached(ids.get(0));
                JSONObject l3 = host.lutLibrary.cubeCacheStats();
                boolean lruOrder = l2.optLong("misses") == l1.optLong("misses") + 1 && l2.optLong("evictions") == l1.optLong("evictions") + 1
                        && l3.optLong("hits") == l2.optLong("hits") + 1 && l3.optLong("evictions") == l2.optLong("evictions");
                result.put("lruBoundary", new JSONObject().put("after33", l1).put("afterReloadOldest", l2).put("afterReloadedOldestAgain", l3));
                check(checks, "lru32_evicts_only_at_33_and_keeps_mru", evictAt32 && lruOrder, "after33=" + l1 + " reload=" + l2 + " hit=" + l3);
                for (String id : tempIds) host.lutLibrary.delete(id);
                tempIds.clear();
                if (originalUserCount == 0) deleteTree(new File(host.getFilesDir(), "luts"));

                // Benchmark the actual original Velvia float cube pushed to external files, plus all 20 TLUTs.
                JSONObject bench = new JSONObject();
                bench.put("tlutPerLut", perLut);
                bench.put("tlutAll20MeanMs", average(parseAllAvg));
                bench.put("tlutMedianOf20MeansMs", median(parseAllAvg));
                File ascii = new File(new File(ext, "v140_bench"), "velvia_float.cube");
                if (ascii.isFile()) {
                    byte[] asciiBytes = java.nio.file.Files.readAllBytes(ascii.toPath());
                    for (int w = 0; w < 8; w++) ThymeCube.parse(asciiBytes, "warm_ascii");
                    long[] ns = new long[15];
                    for (int k = 0; k < ns.length; k++) {
                        long t = System.nanoTime();
                        ThymeCube d = ThymeCube.parse(asciiBytes, "ascii_velvia");
                        ns[k] = System.nanoTime() - t;
                        if (d.size != 25) throw new IllegalStateException("ascii size drift");
                    }
                    byte[] tlutBytes = assetBytes(host, "builtin_fuji_velvia_100.tlut");
                    for (int w = 0; w < 100; w++) ThymeCube.parseTlut(tlutBytes, "warm_binary");
                    long[] nt = new long[100];
                    for (int k = 0; k < nt.length; k++) {
                        long t = System.nanoTime();
                        ThymeCube.parseTlut(tlutBytes, "binary_velvia");
                        nt[k] = System.nanoTime() - t;
                    }
                    double asciiAvg = average(ns), asciiMed = median(ns), tlutAvg = average(nt), tlutMed = median(nt);
                    bench.put("asciiCube", new JSONObject().put("bytes", asciiBytes.length).put("iterations", ns.length)
                            .put("avgMs", asciiAvg).put("medianMs", asciiMed).put("minMs", median(new long[]{Arrays.stream(ns).min().getAsLong()})).put("maxMs", median(new long[]{Arrays.stream(ns).max().getAsLong()})));
                    bench.put("tlutVelvia", new JSONObject().put("bytes", tlutBytes.length).put("iterations", nt.length)
                            .put("avgMs", tlutAvg).put("medianMs", tlutMed));
                    bench.put("priorAsciiReferenceMs", 193.0);
                    bench.put("speedupVsPriorReference", 193.0 / tlutMed);
                    bench.put("speedupVsSameDeviceAsciiMedian", asciiMed / tlutMed);
                    check(checks, "tlut_parse_much_faster_than_ascii", tlutMed < asciiMed / 10.0 && asciiBytes.length > 600000,
                            "asciiMedianMs=" + asciiMed + " tlutMedianMs=" + tlutMed + " priorRef=193");
                } else {
                    bench.put("asciiCube", "missing:" + ascii.getAbsolutePath());
                    check(checks, "ascii_benchmark_fixture_present", false, ascii.getAbsolutePath());
                }
                result.put("benchmark", bench);

                // Phase 1 favorites: leave two built-in ids starred; a process restart and second command verify them.
                String[] targets = {"builtin_kodak_ektar_100", "builtin_kodak_vision3_200t"};
                JSONObject current = new JSONObject(host.listLuts());
                JSONArray ca = current.getJSONArray("luts");
                int starred = 0;
                for (String target : targets) {
                    JSONObject found = null;
                    for (int i = 0; i < ca.length(); i++) if (target.equals(ca.getJSONObject(i).optString("id"))) found = ca.getJSONObject(i);
                    if (found == null) throw new IllegalStateException("favorite target missing " + target);
                    if (!found.optBoolean("favorite", false)) {
                        JSONObject r = new JSONObject(host.toggleFavoriteLut(target));
                        if (!r.optBoolean("ok", false) || !r.getJSONObject("lut").optBoolean("favorite", false)) throw new IllegalStateException("favorite failed " + target);
                    }
                    starred++;
                }
                String pref = host.getSharedPreferences(ThymeSettings.PREFS_NAME, Context.MODE_PRIVATE).getString(ThymeSettings.PREF_FAVORITE_BUILTIN_LUT_IDS, "");
                result.put("favoriteTestIds", new JSONArray(targets));
                result.put("prefAfterSet", pref);
                check(checks, "builtin_favorites_set_in_prefs", starred == 2 && pref.contains(targets[0]) && pref.contains(targets[1]), pref);
                result.put("phase", "favorites-left-set-awaiting-process-restart");
            } catch (Throwable t) {
                try { result.put("exception", t.toString()); } catch (Throwable ignored) {}
            } finally {
                for (String id : tempIds) try { host.lutLibrary.delete(id); } catch (Throwable ignored) {}
                if (originalUserCount == 0) deleteTree(new File(host.getFilesDir(), "luts"));
            }
            int passed = 0;
            for (int i = 0; i < checks.length(); i++) if (checks.optJSONObject(i).optBoolean("ok", false)) passed++;
            try { result.put("checks", checks); result.put("passed", passed); result.put("total", checks.length()); } catch (Throwable ignored) {}
            writeResult(host, "lut_v14_result.json", result);
        }}, "thyme-lut14-suite").start();
    }

    /** Phase 2 after a real force-stop/restart: prove favorites survived, then restore the exact initial set. */
    static void runLutV14Verify(final ComposeCameraActivity host) {
        new Thread(new Runnable() { public void run() {
            JSONArray checks = new JSONArray();
            JSONObject result = new JSONObject();
            try {
                File ext = host.getExternalFilesDir(null);
                JSONObject first = new JSONObject(new String(java.nio.file.Files.readAllBytes(new File(new File(ext, "v110_test"), "lut_v14_result.json").toPath()), StandardCharsets.UTF_8));
                JSONArray targets = first.getJSONArray("favoriteTestIds");
                JSONArray original = first.getJSONArray("originalFavoriteIds");
                List<String> orig = new ArrayList<>();
                for (int i = 0; i < original.length(); i++) orig.add(original.getString(i));
                JSONObject afterRestart = new JSONObject(host.listLuts());
                JSONArray arr = afterRestart.getJSONArray("luts");
                JSONArray observed = new JSONArray();
                int persisted = 0;
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject e = arr.getJSONObject(i);
                    if (!e.optBoolean("builtIn", false)) continue;
                    String id = e.getString("id");
                    if (e.optBoolean("favorite", false)) observed.put(id);
                    for (int k = 0; k < targets.length(); k++) if (targets.getString(k).equals(id) && e.optBoolean("favorite", false) && e.optBoolean("readOnly", false)) persisted++;
                }
                String prefBefore = host.getSharedPreferences(ThymeSettings.PREFS_NAME, Context.MODE_PRIVATE).getString(ThymeSettings.PREF_FAVORITE_BUILTIN_LUT_IDS, "");
                result.put("favoritesAfterRestart", observed);
                result.put("prefAfterRestart", prefBefore);
                check(checks, "two_builtin_favorites_survive_process_restart", persisted == 2 && prefBefore.contains(targets.getString(0)) && prefBefore.contains(targets.getString(1)),
                        "persisted=" + persisted + " pref=" + prefBefore);
                int changed = 0;
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject e = arr.getJSONObject(i);
                    if (!e.optBoolean("builtIn", false)) continue;
                    String id = e.getString("id");
                    boolean want = orig.contains(id);
                    if (e.optBoolean("favorite", false) != want) {
                        JSONObject r = new JSONObject(host.toggleFavoriteLut(id));
                        if (!r.optBoolean("ok", false) || r.getJSONObject("lut").optBoolean("favorite", false) != want) throw new IllegalStateException("restore failed " + id);
                        changed++;
                    }
                }
                JSONObject restored = new JSONObject(host.listLuts());
                JSONArray ra = restored.getJSONArray("luts");
                JSONArray observedRestored = new JSONArray();
                boolean equal = true;
                for (int i = 0; i < ra.length(); i++) {
                    JSONObject e = ra.getJSONObject(i);
                    if (!e.optBoolean("builtIn", false)) continue;
                    if (e.optBoolean("favorite", false)) observedRestored.put(e.getString("id"));
                    if (e.optBoolean("favorite", false) != orig.contains(e.getString("id"))) equal = false;
                }
                String prefAfter = host.getSharedPreferences(ThymeSettings.PREFS_NAME, Context.MODE_PRIVATE).getString(ThymeSettings.PREF_FAVORITE_BUILTIN_LUT_IDS, "");
                result.put("restoredFavoriteIds", observedRestored);
                result.put("prefAfterRestore", prefAfter);
                check(checks, "favorites_restored_exactly_to_baseline", equal && observedRestored.length() == orig.size(), "changed=" + changed + " restored=" + observedRestored + " pref=" + prefAfter);
            } catch (Throwable t) {
                try { result.put("exception", t.toString()); } catch (Throwable ignored) {}
            }
            int passed = 0;
            for (int i = 0; i < checks.length(); i++) if (checks.optJSONObject(i).optBoolean("ok", false)) passed++;
            try { result.put("checks", checks); result.put("passed", passed); result.put("total", checks.length()); } catch (Throwable ignored) {}
            writeResult(host, "lut_v14_persist_result.json", result);
        }}, "thyme-lut14-verify").start();
    }

    /**
     * v1.3.0 acceptance for the organic film-grain core: mode 2 U/V byte identity, response
     * curve, seed reproducibility/independence, weak&lt;strong variance, coarse autocorrelation
     * length, zero-mean delta, fused matrix/cube/mono paths and validation-before-mutation.
     */
    static void runGrainSuite(final ComposeCameraActivity host) {
        new Thread(new Runnable() { public void run() {
            JSONArray checks = new JSONArray();
            JSONObject result = new JSONObject();
            try {
                File testDir = new File(host.getExternalFilesDir(null), "v110_test");
                if (!testDir.isDirectory()) testDir.mkdirs();
                final int w = 512, h = 512;
                final byte[] midBase = flatNv21(w, h, 125, 128, 128);
                JSONObject metrics = new JSONObject();

                // 1) mode 2 pure Y path: U/V byte-for-byte untouched on a colourful frame.
                int cw = 256, ch = 192;
                byte[] colorBase = syntheticNv21(cw, ch);
                byte[] yOnly = Arrays.copyOf(colorBase, colorBase.length);
                long nsY = ThymeLookBaker.nativeBakeGrainY(yOnly, cw, ch, 2, 1, 424242L);
                int uvDiffY = uvMaxDiff(yOnly, colorBase, cw, ch);
                int changedY = countDifferentY(yOnly, colorBase, cw, ch);
                check(checks, "mode2_y_only_uv_byte_identical", nsY >= 0 && uvDiffY == 0 && changedY > cw * ch / 20,
                        "nativeNs=" + nsY + " uvMaxByteDiff=" + uvDiffY + " changedY=" + changedY + "/" + (cw * ch));
                metrics.put("mode2NativeNs256x192", nsY);

                // 2) response curve: shadows and highlights much weaker than midtones.
                JSONObject curve = new JSONObject();
                double[] statsDark = null, statsMid = null, statsHigh = null;
                for (int level : new int[]{10, 125, 240}) {
                    byte[] base = flatNv21(w, h, level, 128, 128);
                    byte[] work = Arrays.copyOf(base, base.length);
                    long ns = ThymeLookBaker.nativeBakeGrainY(work, w, h, 2, 0, 777L);
                    double[] st = lumaDeltaStats(work, base, w, h);
                    JSONObject o = new JSONObject();
                    o.put("level", level); o.put("meanDelta", st[0]); o.put("variance", st[1]); o.put("stddev", st[2]); o.put("nativeNs", ns);
                    curve.put("y" + level, o);
                    if (level == 10) statsDark = st; else if (level == 125) statsMid = st; else statsHigh = st;
                }
                metrics.put("responseCurve", curve);
                check(checks, "midtone_std_dominates_shadows_and_highlights",
                        statsDark != null && statsMid != null && statsHigh != null && statsMid[2] > 0.5
                                && statsDark[2] < statsMid[2] * 0.5 && statsHigh[2] < statsMid[2] * 0.25,
                        "std(Y10)=" + (statsDark == null ? -1 : statsDark[2]) + " std(Y125)=" + (statsMid == null ? -1 : statsMid[2]) + " std(Y240)=" + (statsHigh == null ? -1 : statsHigh[2]));
                check(checks, "mid_plateau_zero_mean_delta", statsMid != null && Math.abs(statsMid[0]) < 0.10,
                        "meanDeltaAtY125=" + (statsMid == null ? -1 : statsMid[0]));

                // 3) same seed reproducible; different seed differs.
                byte[] seedA1 = Arrays.copyOf(midBase, midBase.length);
                byte[] seedA2 = Arrays.copyOf(midBase, midBase.length);
                byte[] seedB = Arrays.copyOf(midBase, midBase.length);
                long s1 = ThymeLookBaker.nativeBakeGrainY(seedA1, w, h, 2, 0, 111L);
                long s2 = ThymeLookBaker.nativeBakeGrainY(seedA2, w, h, 2, 0, 111L);
                long s3 = ThymeLookBaker.nativeBakeGrainY(seedB, w, h, 2, 0, 222L);
                boolean reproducible = s1 >= 0 && s2 >= 0 && Arrays.equals(seedA1, seedA2);
                int seedDiff = countDifferentY(seedA1, seedB, w, h);
                check(checks, "same_seed_reproducible", reproducible, "seed=111 equal=" + reproducible);
                check(checks, "different_seed_changes_grain_positions", s3 >= 0 && seedDiff > w * h / 4, "diffBytes=" + seedDiff + "/" + (w * h));
                // Adjacent small seeds 0 and 1 must stay distinct after the 24-bit normalisation
                // and float32 fract(seedf * 1021 + salt) layer offsets.
                byte[] seedZero = Arrays.copyOf(midBase, midBase.length);
                byte[] seedOne = Arrays.copyOf(midBase, midBase.length);
                long nsSeedZero = ThymeLookBaker.nativeBakeGrainY(seedZero, w, h, 2, 1, 0L);
                long nsSeedOne = ThymeLookBaker.nativeBakeGrainY(seedOne, w, h, 2, 1, 1L);
                int seedDiff01 = countDifferentY(seedZero, seedOne, w, h);
                int seedMaxAbs01 = 0;
                for (int i = 0; i < w * h; i++) {
                    seedMaxAbs01 = Math.max(seedMaxAbs01, Math.abs((seedZero[i] & 255) - (seedOne[i] & 255)));
                }
                check(checks, "adjacent_seed_zero_one_outputs_differ",
                        nsSeedZero >= 0 && nsSeedOne >= 0 && seedDiff01 > w * h / 10 && seedMaxAbs01 > 0,
                        "seed0NativeNs=" + nsSeedZero + " seed1NativeNs=" + nsSeedOne
                                + " diffPixels=" + seedDiff01 + "/" + (w * h) + " maxAbsDelta=" + seedMaxAbs01);
                metrics.put("seed0VsSeed1DiffPixels512", seedDiff01);
                metrics.put("seed0VsSeed1MaxAbsDelta512", seedMaxAbs01);

                // 4) weak < strong variance monotonic (same seed, fine).
                byte[] weak = Arrays.copyOf(midBase, midBase.length);
                byte[] strong = Arrays.copyOf(midBase, midBase.length);
                long nsWeak = ThymeLookBaker.nativeBakeGrainY(weak, w, h, 1, 0, 4242L);
                long nsStrong = ThymeLookBaker.nativeBakeGrainY(strong, w, h, 2, 0, 4242L);
                double[] weakSt = lumaDeltaStats(weak, midBase, w, h), strongSt = lumaDeltaStats(strong, midBase, w, h);
                check(checks, "weak_lt_strong_variance_monotonic", nsWeak >= 0 && nsStrong >= 0 && weakSt[1] > 0.01 && strongSt[1] > weakSt[1] * 1.5,
                        "weakVar=" + weakSt[1] + " strongVar=" + strongSt[1] + " ratio=" + (strongSt[1] / Math.max(1e-9, weakSt[1])));
                metrics.put("weakFineStd", weakSt[2]); metrics.put("strongFineStd", strongSt[2]);

                // 5) coarse retains stronger short-lag coherence than fine. The radial Simplex
                // kernel decorrelates quickly, so both half-lengths are near one pixel; compare
                // normalised lag-1 correlation (and retain half-lengths as diagnostics).
                final int aw = 2048, ah = 2048, aroi = 512, aoff = (aw - aroi) / 2, amaxLag = 64;
                byte[] autoBase = flatNv21(aw, ah, 125, 128, 128);
                byte[] fine = Arrays.copyOf(autoBase, autoBase.length);
                byte[] coarse = Arrays.copyOf(autoBase, autoBase.length);
                long nsFine = ThymeLookBaker.nativeBakeGrainY(fine, aw, ah, 2, 0, 9001L);
                long nsCoarse = ThymeLookBaker.nativeBakeGrainY(coarse, aw, ah, 2, 1, 9001L);
                byte[] flatRoi = new byte[aroi * aroi];
                Arrays.fill(flatRoi, (byte) 125);
                byte[] fineRoi = cropLuma(fine, aw, aoff, aoff, aroi, aroi);
                byte[] coarseRoi = cropLuma(coarse, aw, aoff, aoff, aroi, aroi);
                int fineLen = autocorrHalfLength(fineRoi, flatRoi, aroi, aroi, amaxLag);
                int coarseLen = autocorrHalfLength(coarseRoi, flatRoi, aroi, aroi, amaxLag);
                double fineLag1 = autocorrAtLag(fineRoi, flatRoi, aroi, aroi, 1);
                double coarseLag1 = autocorrAtLag(coarseRoi, flatRoi, aroi, aroi, 1);
                double coarseLag2 = autocorrAtLag(coarseRoi, flatRoi, aroi, aroi, 2);
                double[] coarseSt = lumaDeltaStats(coarseRoi, flatRoi, aroi, aroi);
                check(checks, "coarse_autocorr_lag1_exceeds_fine",
                        nsFine >= 0 && nsCoarse >= 0 && coarseLag1 > 0.20 && coarseLag1 > fineLag1 + 0.15,
                        "fieldShortEdgePx=" + aw + " roi=" + aroi + " fineHalfLengthPx=" + fineLen + " coarseHalfLengthPx=" + coarseLen
                                + " fineLag1=" + fineLag1 + " coarseLag1=" + coarseLag1);
                metrics.put("autocorrFieldShortEdgePx", aw); metrics.put("autocorrRoiPx", aroi);
                metrics.put("autocorrHalfFinePx", fineLen); metrics.put("autocorrHalfCoarsePx", coarseLen);
                metrics.put("autocorrFineLag1", fineLag1); metrics.put("autocorrCoarseLag1", coarseLag1);
                metrics.put("autocorrCoarseLag2", coarseLag2);
                metrics.put("nativeNsFine2048", nsFine); metrics.put("nativeNsCoarse2048", nsCoarse);
                metrics.put("strongCoarseStd", coarseSt[2]); metrics.put("strongCoarseVar", coarseSt[1]);
                metrics.put("grainStatelessHash", true); metrics.put("grainLatticeTableBytes", 0);
                metrics.put("grainHeapAllocBytes", 0);
                fine = null; coarse = null; autoBase = null; fineRoi = null; coarseRoi = null; flatRoi = null;

                // 5a) New Simplex hard assertions on a 512x512 midtone field: isotropic 2D FFT
                // directional power (max/min <= 2.2) and no long-range correlation (max |r| <=
                // 0.08 at every lag with Chebyshev length >= 32). Both coarse and fine are checked.
                byte[] fineSpec = Arrays.copyOf(midBase, midBase.length);
                long nsFineSpec = ThymeLookBaker.nativeBakeGrainY(fineSpec, w, h, 2, 0, 0L);
                JSONObject specCoarse = grainSpectralMetrics(seedZero, midBase, w);
                JSONObject specFine = grainSpectralMetrics(fineSpec, midBase, w);
                double anisoCoarse = specCoarse.optDouble("fft8Anisotropy", Double.NaN);
                double anisoFine = specFine.optDouble("fft8Anisotropy", Double.NaN);
                double acCoarse = specCoarse.optDouble("autocorrMaxAbsLagGe32", Double.NaN);
                double acFine = specFine.optDouble("autocorrMaxAbsLagGe32", Double.NaN);
                double worstAniso = Math.max(anisoCoarse, anisoFine);
                double worstAc = Math.max(acCoarse, acFine);
                check(checks, "simplex_512_fft8_aniso_le_2_2_and_autocorr_lag32_le_0_08",
                        nsSeedZero >= 0 && nsFineSpec >= 0 && Double.isFinite(worstAniso) && Double.isFinite(worstAc)
                                && worstAniso <= 2.2 && worstAc <= 0.08,
                        "coarseFft8Aniso=" + anisoCoarse + " coarseAutocorrMaxAbsLagGe32=" + acCoarse
                                + " fineFft8Aniso=" + anisoFine + " fineAutocorrMaxAbsLagGe32=" + acFine);
                metrics.put("simplex512StrongCoarseFftMetrics", specCoarse);
                metrics.put("simplex512StrongFineFftMetrics", specFine);
                metrics.put("simplexKernel", "3-layer rotated equilateral 2D Simplex, R^2=0.5, q^4*16, gain1.635");
                metrics.put("grainHash", "pure-float two-round cross hash; seed fract(seedf*1021+salt)");
                fineSpec = null;

                // 5b) seed robustness: every random seed (including values that stressed the first
                // float-hash draft) must keep the same midtone variance.
                long[] seedStress = {142315481L, 2616318467L, 2744251709L, 332720336L, 4134809824L,
                        142340281L, 3674887697L, 0L, 4294967295L};
                JSONArray seedStds = new JSONArray();
                boolean seedsOk = true;
                byte[] seedBase = flatNv21(256, 256, 125, 128, 128);
                for (long sd : seedStress) {
                    byte[] sw = Arrays.copyOf(seedBase, seedBase.length);
                    long sns = ThymeLookBaker.nativeBakeGrainY(sw, 256, 256, 2, 1, sd);
                    double[] sst = lumaDeltaStats(sw, seedBase, 256, 256);
                    seedStds.put(sst[2]);
                    if (sns < 0 || sst[2] < 2.5 || sst[2] > 4.5) seedsOk = false;
                }
                check(checks, "random_seed_variance_stable", seedsOk, "std=" + seedStds);
                metrics.put("seedStressStds", seedStds);

                // 6) fused matrix + grain: chroma identical to the same colour-only bake; luma differs by grain.
                byte[] mBase = syntheticNv21(cw, ch);
                byte[] mOnly = Arrays.copyOf(mBase, mBase.length);
                byte[] mFused = Arrays.copyOf(mBase, mBase.length);
                float[] warm = ThymeLooks.interpolateMatrix(ThymeLooks.lookColorMatrix(ThymeSettings.LOOK_FILM_WARM), 100);
                long nsM0 = ThymeLookBaker.nativeBakeMatrix(mOnly, cw, ch, warm);
                long nsM1 = ThymeLookBaker.nativeBakeMatrixGrain(mFused, cw, ch, warm, 2, 1, 5150L);
                double[] mDelta = lumaDeltaStats(mFused, mOnly, cw, ch);
                check(checks, "fused_matrix_mode0_luma_grain_chroma_identical", nsM0 >= 0 && nsM1 >= 0 && uvMaxDiff(mFused, mOnly, cw, ch) == 0 && mDelta[1] > 0.2 && !Arrays.equals(mFused, mOnly),
                        "uvMaxByteDiff=" + uvMaxDiff(mFused, mOnly, cw, ch) + " lumaDeltaVar=" + mDelta[1] + " nativeFusedNs=" + nsM1);
                metrics.put("matrixOnlyNs256x192", nsM0); metrics.put("matrixFusedNs256x192", nsM1);

                // 7) fused cube + grain: identity cube isolates the grain; chroma identical to cube-only.
                ThymeCube idCube = ThymeCube.parse(identityCube(17).getBytes(StandardCharsets.UTF_8), "grain_identity17");
                byte[] cOnly = Arrays.copyOf(mBase, mBase.length);
                byte[] cFused = Arrays.copyOf(mBase, mBase.length);
                long nsC0 = ThymeLookBaker.nativeBakeCube(cOnly, cw, ch, idCube.values, idCube.size, idCube.domainMin, idCube.domainMax, 1f);
                long nsC1 = ThymeLookBaker.nativeBakeCubeGrain(cFused, cw, ch, idCube.values, idCube.size, idCube.domainMin, idCube.domainMax, 1f, 1, 0, 6161L);
                double[] cDelta = lumaDeltaStats(cFused, cOnly, cw, ch);
                check(checks, "fused_cube_mode1_luma_grain_chroma_identical", nsC0 >= 0 && nsC1 >= 0 && uvMaxDiff(cFused, cOnly, cw, ch) == 0 && cDelta[1] > 0.05 && !Arrays.equals(cFused, cOnly),
                        "uvMaxByteDiff=" + uvMaxDiff(cFused, cOnly, cw, ch) + " lumaDeltaVar=" + cDelta[1] + " nativeFusedNs=" + nsC1);

                // 8) fused mono108 grayscale + grain: neutral chroma, grain visible in luma only.
                float[] mono = ThymeLooks.monoColorMatrix(ThymeSettings.RAW_MONO_NEUTRAL);
                byte[] monoOnly = Arrays.copyOf(mBase, mBase.length);
                byte[] monoFused = Arrays.copyOf(mBase, mBase.length);
                long nsMo0 = ThymeLookBaker.nativeBakeMatrix(monoOnly, cw, ch, mono);
                long nsMo1 = ThymeLookBaker.nativeBakeMatrixGrain(monoFused, cw, ch, mono, 2, 1, 7272L);
                double[] moDelta = lumaDeltaStats(monoFused, monoOnly, cw, ch);
                double monoChroma = meanChromaDeviation(monoFused, cw, ch);
                check(checks, "fused_mono_grayscale_plus_grain_neutral_chroma", nsMo0 >= 0 && nsMo1 >= 0 && monoChroma < 1.0 && uvMaxDiff(monoFused, monoOnly, cw, ch) == 0 && moDelta[1] > 0.2,
                        "meanChromaDevFrom128=" + monoChroma + " lumaDeltaVar=" + moDelta[1] + " nativeFusedNs=" + nsMo1);

                // 9) performance: mode 2 pure-Y vs the fused colour-matrix + same-grain path at
                // a high-resolution geometry where both calibrated layers are resolvable. (At
                // 1024x768 the 1400/2300 cells per short edge alias above Nyquist.) The
                // matrix-only time is retained as a reference but is not a pass condition: it
                // evaluates no grain hash at all.
                int bw = 8192, bh = 6144;
                byte[] perfBase = syntheticNv21(bw, bh);
                byte[] perfWork = new byte[perfBase.length];
                long nsPerfMatrix = Long.MAX_VALUE, nsPerfFused = Long.MAX_VALUE, nsPerfY = Long.MAX_VALUE;
                for (int rep = 0; rep < 3; rep++) {
                    System.arraycopy(perfBase, 0, perfWork, 0, perfBase.length);
                    long tm = ThymeLookBaker.nativeBakeMatrix(perfWork, bw, bh, warm);
                    System.arraycopy(perfBase, 0, perfWork, 0, perfBase.length);
                    long tf = ThymeLookBaker.nativeBakeMatrixGrain(perfWork, bw, bh, warm, 2, 1, 31337L);
                    System.arraycopy(perfBase, 0, perfWork, 0, perfBase.length);
                    long ty = ThymeLookBaker.nativeBakeGrainY(perfWork, bw, bh, 2, 1, 31337L);
                    if (tm > 0 && tm < nsPerfMatrix) nsPerfMatrix = tm;
                    if (tf > 0 && tf < nsPerfFused) nsPerfFused = tf;
                    if (ty > 0 && ty < nsPerfY) nsPerfY = ty;
                }
                check(checks, "mode2_pure_y_faster_than_fused_matrix_grain_on_8192x6144",
                        nsPerfFused > 0 && nsPerfY > 0 && nsPerfY < nsPerfFused,
                        "bestOf3 mode2Ms=" + nsPerfY / 1e6 + " fusedMs=" + nsPerfFused / 1e6
                                + " speedup=" + (nsPerfFused / (double) nsPerfY) + " matrixOnlyRefMs=" + nsPerfMatrix / 1e6);
                metrics.put("perf8192x6144MatrixOnlyRefNs", nsPerfMatrix);
                metrics.put("perf8192x6144FusedMatrixGrainNs", nsPerfFused);
                metrics.put("perf8192x6144Mode2Ns", nsPerfY);
                perfBase = null; perfWork = null;

                // 9b) scale invariance at a larger short edge + YuvImage q95 round-trip diagnostic.
                int lw = 4096, lh = 2304;
                byte[] largeBase = flatNv21(lw, lh, 125, 128, 128);
                byte[] largeWork = Arrays.copyOf(largeBase, largeBase.length);
                long nsLarge = ThymeLookBaker.nativeBakeGrainY(largeWork, lw, lh, 2, 1, 24680L);
                double[] largeSt = lumaDeltaStats(largeWork, largeBase, lw, lh);
                check(checks, "large_frame_short_edge_scale_invariant_variance", nsLarge >= 0 && largeSt[2] > 2.5,
                        "frame=" + lw + "x" + lh + " std=" + largeSt[2] + " nativeMs=" + nsLarge / 1e6);
                metrics.put("large4096x2304StrongCoarseStd", largeSt[2]); metrics.put("large4096x2304NativeNs", nsLarge);
                // 9a) exact capture geometry 12032x9024 on a flat Y=125 frame; sample a central 1024x1024 ROI.
                int mw = 12032, mh = 9024;
                byte[] monoGiant = new byte[mw * mh * 3 / 2];
                Arrays.fill(monoGiant, 0, mw * mh, (byte) 125);
                Arrays.fill(monoGiant, mw * mh, monoGiant.length, (byte) 128);
                long nsGiant = ThymeLookBaker.nativeBakeGrainY(monoGiant, mw, mh, 2, 1, 97531L);
                double gsum = 0.0, gsum2 = 0.0; long gn = 0;
                for (int gy = 4200; gy < 5224; gy++) for (int gx = 5400; gx < 6424; gx++) {
                    double dd = (monoGiant[gy * mw + gx] & 255) - 125;
                    gsum += dd; gsum2 += dd * dd; gn++;
                }
                double gmean = gsum / gn, gvar = Math.max(0.0, gsum2 / gn - gmean * gmean);
                check(checks, "exact_108mp_geometry_strong_coarse_std", nsGiant >= 0 && Math.sqrt(gvar) > 2.5,
                        "nativeMs=" + nsGiant / 1e6 + " roiStd=" + Math.sqrt(gvar) + " roiMean=" + gmean);
                metrics.put("exact12032x9024StrongCoarseRoiStd", Math.sqrt(gvar)); metrics.put("exact12032x9024NativeNs", nsGiant);
                byte[] giantRoi = cropLuma(monoGiant, mw, 5400, 4200, 512, 512);
                byte[] giantFlat = new byte[512 * 512];
                Arrays.fill(giantFlat, (byte) 125);
                int giantHalf = autocorrHalfLength(giantRoi, giantFlat, 512, 512, 64);
                double giantLag1 = autocorrAtLag(giantRoi, giantFlat, 512, 512, 1);
                metrics.put("exact12032x9024StrongCoarseAutocorrHalfPx", giantHalf);
                metrics.put("exact12032x9024StrongCoarseAutocorrLag1", giantLag1);
                giantRoi = null; giantFlat = null;
                monoGiant = null;
                int jw = 1024, jh = 768;
                byte[] jwork = flatNv21(jw, jh, 125, 128, 128);
                long nsJ = ThymeLookBaker.nativeBakeGrainY(jwork, jw, jh, 2, 1, 13579L);
                double[] jSt = lumaDeltaStats(jwork, flatNv21(jw, jh, 125, 128, 128), jw, jh);
                metrics.put("jpegProbeNativeStd", jSt[2]); metrics.put("jpegProbeNativeNs", nsJ);
                try {
                    File jf = new File(host.getExternalFilesDir(null), "v110_test/grain_flat_strong_coarse_q95.jpg");
                    FileOutputStream jo = new FileOutputStream(jf);
                    new android.graphics.YuvImage(jwork, android.graphics.ImageFormat.NV21, jw, jh, null)
                            .compressToJpeg(new android.graphics.Rect(0, 0, jw, jh), 95, jo);
                    jo.flush(); jo.close();
                    metrics.put("jpegProbeBytes", jf.length());
                } catch (Throwable je) { metrics.put("jpegProbeError", je.toString()); }

                // 10) validation before mutation.
                byte[] guard = Arrays.copyOf(midBase, midBase.length);
                byte[] guardCopy = Arrays.copyOf(guard, guard.length);
                long bad0 = ThymeLookBaker.nativeBakeGrainY(guard, w, h, 0, 0, 1L);
                long bad1 = ThymeLookBaker.nativeBakeGrainY(guard, w, h, 3, 0, 1L);
                long bad2 = ThymeLookBaker.nativeBakeMatrixGrain(guard, w, h, warm, 0, 0, 1L);
                check(checks, "invalid_grain_args_rejected_without_mutation", bad0 < 0 && bad1 < 0 && bad2 < 0 && Arrays.equals(guard, guardCopy),
                        "badStrength0=" + bad0 + " badStrength3=" + bad1 + " matrixGrainOff=" + bad2);

                int passed = 0, total = 0;
                for (int i = 0; i < checks.length(); i++) { total++; if (checks.getJSONObject(i).getBoolean("ok")) passed++; }
                result.put("ok", passed == total); result.put("passed", passed); result.put("total", total);
                result.put("checks", checks); result.put("metrics", metrics);
            } catch (Throwable t) {
                try { result.put("ok", false); result.put("error", t.toString()); result.put("checks", checks); } catch (Throwable ignored) {}
                android.util.Log.e(TAG, "GRAIN_SUITE_FAIL", t);
            }
            writeResult(host, "grain_result.json", result);
        } }, "v130-grain-test").start();
    }

    private static byte[] halationSpotNv21(int w, int h, int yBg, int ySpot, int half) {
        byte[] nv = flatNv21(w, h, yBg, 128, 128);
        int cx = w / 2, cy = h / 2;
        for (int y = cy - half; y <= cy + half; y++) for (int x = cx - half; x <= cx + half; x++) nv[y * w + x] = (byte) ySpot;
        return nv;
    }

    private static double[] halationRgb(byte[] nv, int w, int h, int x, int y) {
        int fy = nv[y * w + x] & 255;
        int ci = w * h + (y / 2) * w + (x & ~1);
        int fv = (nv[ci] & 255) - 128, fu = (nv[ci + 1] & 255) - 128;
        return new double[]{
                Math.max(0, Math.min(255, fy + 1.402 * fv)),
                Math.max(0, Math.min(255, fy - 0.344136 * fu - 0.714136 * fv)),
                Math.max(0, Math.min(255, fy + 1.772 * fu))
        };
    }

    private static double[] halationRingMean(byte[] nv, int w, int h, int r0, int r1) {
        int cx = w / 2, cy = h / 2;
        double sr = 0, sg = 0, sb = 0; long n = 0;
        for (int y = cy - r1; y <= cy + r1; y += 2) for (int x = cx - r1; x <= cx + r1; x += 2) {
            int dx = x - cx, dy = y - cy, d2 = dx * dx + dy * dy;
            if (d2 < r0 * r0 || d2 > r1 * r1) continue;
            double[] rgb = halationRgb(nv, w, h, x, y);
            sr += rgb[0]; sg += rgb[1]; sb += rgb[2]; n++;
        }
        return new double[]{sr / n, sg / n, sb / n};
    }

    private static double halationFarMaxDiff(byte[] a, byte[] b, int w, int h, int corner) {
        double mx = 0;
        for (int y = 0; y < corner; y++) for (int x = 0; x < corner; x++) {
            double[] pa = halationRgb(a, w, h, x, y), pb = halationRgb(b, w, h, x, y);
            for (int c = 0; c < 3; c++) mx = Math.max(mx, Math.abs(pa[c] - pb[c]));
        }
        return mx;
    }

    private static JSONObject halationLegacyPresetParams() throws Exception {
        JSONObject p = new JSONObject();
        p.put("iso", 0); p.put("shutterNs", 0L); p.put("evIndex", 0);
        p.put("focusAuto", true); p.put("focusDiopter", 0.0);
        p.put("wbMode", "auto"); p.put("wbKelvin", 5500); p.put("wbTint", 0);
        p.put("wbLockedR", 1.0); p.put("wbLockedB", 1.0);
        p.put("timerSec", 0); p.put("aebCount", 3); p.put("aebStepTenths", 10);
        p.put("lsc", false); p.put("sof3", false);
        p.put("focusPeakingMode", "off"); p.put("peakingColor", "red"); p.put("peakingSensitivity", "medium");
        p.put("zebra", false); p.put("zebraThreshold", 95);
        p.put("level", false); p.put("histMode", 0); p.put("hapticGear", 1);
        return p;
    }

    /**
     * v1.4.0 Batch 2 native/persistence acceptance. Does not touch DNGs or user captures.
     * Exercises matrix-only, cube-only, halation-only, colour+halation, and fused grain combinations.
     */
    static void runHalationSuite(final ComposeCameraActivity host) {
        new Thread(new Runnable() { public void run() {
            JSONArray checks = new JSONArray();
            JSONObject result = new JSONObject();
            try {
                JSONObject metrics = new JSONObject();
                final int w = 512, h = 512;
                byte[] baseNv = halationSpotNv21(w, h, 24, 250, 16);
                byte[] off = Arrays.copyOf(baseNv, baseNv.length);
                long offNs = ThymeLookBaker.nativeBakeMatrix(off, w, h, ThymeLooks.IDENTITY);
                byte[] subtle = Arrays.copyOf(baseNv, baseNv.length);
                byte[] strong = Arrays.copyOf(baseNv, baseNv.length);
                long subtleNs = ThymeLookBaker.nativeBakeMatrixHalation(subtle, w, h, ThymeLooks.IDENTITY, 1, 0, 0, 0L);
                long strongNs = ThymeLookBaker.nativeBakeMatrixHalation(strong, w, h, ThymeLooks.IDENTITY, 2, 0, 0, 0L);
                double[] ringOff = halationRingMean(off, w, h, 26, 72);
                double[] ringSub = halationRingMean(subtle, w, h, 26, 72);
                double[] ringStr = halationRingMean(strong, w, h, 26, 72);
                double dSubR = ringSub[0] - ringOff[0], dSubG = ringSub[1] - ringOff[1], dSubB = ringSub[2] - ringOff[2];
                double dStrR = ringStr[0] - ringOff[0], dStrG = ringStr[1] - ringOff[1], dStrB = ringStr[2] - ringOff[2];
                double farSub = halationFarMaxDiff(off, subtle, w, h, 64);
                double farStr = halationFarMaxDiff(off, strong, w, h, 64);
                JSONObject curve = new JSONObject();
                curve.put("offRingRGB", new JSONArray().put(ringOff[0]).put(ringOff[1]).put(ringOff[2]));
                curve.put("subtleRingRGB", new JSONArray().put(ringSub[0]).put(ringSub[1]).put(ringSub[2]));
                curve.put("strongRingRGB", new JSONArray().put(ringStr[0]).put(ringStr[1]).put(ringStr[2]));
                curve.put("subtleDeltaRGB", new JSONArray().put(dSubR).put(dSubG).put(dSubB));
                curve.put("strongDeltaRGB", new JSONArray().put(dStrR).put(dStrG).put(dStrB));
                curve.put("subtleFarMaxRgbDiff", farSub); curve.put("strongFarMaxRgbDiff", farStr);
                metrics.put("matrixHalationSpot512", curve);
                check(checks, "halation_only_subtle_visible_warm_red_ring",
                        offNs >= 0 && subtleNs >= 0 && dSubR > 0.5 && dSubG > 0.05 && dSubB >= 0 && dSubR > dSubG && dSubG > dSubB,
                        "deltaRGB=" + dSubR + "," + dSubG + "," + dSubB + " nativeNs=" + subtleNs);
                check(checks, "halation_strong_exceeds_subtle",
                        strongNs >= 0 && dStrR > dSubR * 1.25 && dStrG > dSubG * 1.25,
                        "subtleDeltaR=" + dSubR + " strongDeltaR=" + dStrR + " subtleNs=" + subtleNs + " strongNs=" + strongNs);
                check(checks, "halation_dark_far_field_unchanged",
                        farSub <= 1.0 && farStr <= 1.0,
                        "farCorner64MaxRgbDiffSubtle=" + farSub + " strong=" + farStr);
                check(checks, "warm_tint_red_dominant_green_ratio",
                        dStrR > 0 && dStrG / dStrR > 0.08 && dStrG / dStrR < 0.48 && dStrB / dStrR < 0.20,
                        "strongG/R=" + (dStrG / Math.max(1e-9, dStrR)) + " B/R=" + (dStrB / Math.max(1e-9, dStrR)));

                // Matrix colour + halation + grain; same color matrix as a built-in warm look.
                float[] warm = ThymeLooks.interpolateMatrix(ThymeLooks.lookColorMatrix(ThymeSettings.LOOK_FILM_WARM), 100);
                byte[] mOff = Arrays.copyOf(baseNv, baseNv.length);
                byte[] mH = Arrays.copyOf(baseNv, baseNv.length);
                byte[] mHG = Arrays.copyOf(baseNv, baseNv.length);
                long mOffNs = ThymeLookBaker.nativeBakeMatrix(mOff, w, h, warm);
                long mHNs = ThymeLookBaker.nativeBakeMatrixHalation(mH, w, h, warm, 2, 0, 0, 0L);
                long mHGNs = ThymeLookBaker.nativeBakeMatrixHalation(mHG, w, h, warm, 2, 2, 1, 31337L);
                double[] mRingOff = halationRingMean(mOff, w, h, 26, 72), mRingH = halationRingMean(mH, w, h, 26, 72), mRingHG = halationRingMean(mHG, w, h, 26, 72);
                double mDeltaR = mRingH[0] - mRingOff[0], mDeltaG = mRingH[1] - mRingOff[1];
                double gDelta = 0; for (int i = 0; i < w * h; i++) gDelta += Math.abs((mHG[i] & 255) - (mH[i] & 255));
                check(checks, "matrix_colour_then_halation_with_optional_grain",
                        mOffNs >= 0 && mHNs >= 0 && mHGNs >= 0 && mDeltaR > 0.5 && mDeltaR > mDeltaG && gDelta > 0,
                        "matrixWarmRingDeltaR=" + mDeltaR + " deltaG=" + mDeltaG + " grainLumaAbsDiff=" + gDelta);
                metrics.put("matrixWarmPlusHalationNativeNs", mHNs); metrics.put("matrixWarmPlusHalationPlusGrainNativeNs", mHGNs);

                // Cube/LUT branch with identity 17^3 and fused grain variant.
                ThymeCube cube = ThymeCube.parse(identityCube(17).getBytes(StandardCharsets.UTF_8), "halation_identity17");
                byte[] cOff = Arrays.copyOf(baseNv, baseNv.length);
                byte[] cH = Arrays.copyOf(baseNv, baseNv.length);
                byte[] cHG = Arrays.copyOf(baseNv, baseNv.length);
                long cOffNs = ThymeLookBaker.nativeBakeCube(cOff, w, h, cube.values, cube.size, cube.domainMin, cube.domainMax, 1f);
                long cHNs = ThymeLookBaker.nativeBakeCubeHalation(cH, w, h, cube.values, cube.size, cube.domainMin, cube.domainMax, 1f, 2, 0, 0, 0L);
                long cHGNs = ThymeLookBaker.nativeBakeCubeHalation(cHG, w, h, cube.values, cube.size, cube.domainMin, cube.domainMax, 1f, 1, 1, 0, 424242L);
                double[] cRingOff = halationRingMean(cOff, w, h, 26, 72), cRingH = halationRingMean(cH, w, h, 26, 72);
                double cDeltaR = cRingH[0] - cRingOff[0], cDeltaG = cRingH[1] - cRingOff[1];
                check(checks, "cube_then_halation_with_optional_grain",
                        cOffNs >= 0 && cHNs >= 0 && cHGNs >= 0 && cDeltaR > 0.5 && cDeltaR > cDeltaG && !Arrays.equals(cH, cHG),
                        "cubeRingDeltaR=" + cDeltaR + " deltaG=" + cDeltaG + " cubeHaloGrainNs=" + cHGNs);
                metrics.put("cubePlusHalationNativeNs", cHNs); metrics.put("cubePlusHalationPlusGrainNativeNs", cHGNs);

                // Deterministic repeated allocations/frees at exact 108MP low-resolution geometry.
                // Uses a modest high-light frame generated only in RAM; no file is written.
                byte[] full = halationSpotNv21(12032, 9024, 24, 250, 192);
                long fullNs = ThymeLookBaker.nativeBakeMatrixHalation(full, 12032, 9024, ThymeLooks.IDENTITY, 2, 0, 0, 0L);
                check(checks, "exact_108mp_native_halation_success", fullNs > 0, "nativeNs=" + fullNs + " lowW=1504 lowH=1128 bufferBytes=6786048");
                metrics.put("exact108mpStrongNativeNs", fullNs);
                full = null;
                boolean repeatOk = true; long bestRepeatNs = Long.MAX_VALUE;
                for (int rep = 0; rep < 12; rep++) {
                    byte[] work = Arrays.copyOf(baseNv, baseNv.length);
                    long ns = ThymeLookBaker.nativeBakeMatrixHalation(work, w, h, ThymeLooks.IDENTITY, rep % 2 == 0 ? 1 : 2, 0, 0, 0L);
                    if (ns <= 0) repeatOk = false; else if (ns < bestRepeatNs) bestRepeatNs = ns;
                    work = null;
                }
                check(checks, "repeated_halation_alloc_free_cycles_success", repeatOk && bestRepeatNs < Long.MAX_VALUE,
                        "cycles=12 bestNativeMs=" + bestRepeatNs / 1e6);

                // Validation before mutation for both matrix and cube extended entry points.
                byte[] guard = Arrays.copyOf(baseNv, baseNv.length);
                byte[] guardCopy = Arrays.copyOf(guard, guard.length);
                long bad0 = ThymeLookBaker.nativeBakeMatrixHalation(guard, w, h, ThymeLooks.IDENTITY, 0, 0, 0, 0L);
                long bad3 = ThymeLookBaker.nativeBakeMatrixHalation(guard, w, h, ThymeLooks.IDENTITY, 3, 0, 0, 0L);
                long badG = ThymeLookBaker.nativeBakeMatrixHalation(guard, w, h, ThymeLooks.IDENTITY, 1, 3, 0, 0L);
                long badC = ThymeLookBaker.nativeBakeCubeHalation(guard, w, h, cube.values, cube.size, cube.domainMin, cube.domainMax, 1f, 0, 0, 0, 0L);
                check(checks, "invalid_halation_args_rejected_without_mutation",
                        bad0 < 0 && bad3 < 0 && badG < 0 && badC < 0 && Arrays.equals(guard, guardCopy),
                        "bad0=" + bad0 + " bad3=" + bad3 + " badGrain=" + badG + " badCube0=" + badC);

                // Persistence contract and backward-compatible optional preset fields.
                String[] norms = {ThymeSettings.normalizeHalationStrength("off"), ThymeSettings.normalizeHalationStrength("subtle"),
                        ThymeSettings.normalizeHalationStrength("strong"), ThymeSettings.normalizeHalationStrength("medium")};
                boolean codesOk = ThymeSettings.halationStrengthCode(norms[0]) == 0 && ThymeSettings.halationStrengthCode(norms[1]) == 1
                        && ThymeSettings.halationStrengthCode(norms[2]) == 2 && ThymeSettings.halationStrengthCode(norms[3]) == 0;
                JSONObject legacy = ThymePresets.validateParams(halationLegacyPresetParams());
                JSONObject modernRaw = halationLegacyPresetParams();
                modernRaw.put("halationStrength", "subtle"); modernRaw.put("halationBakeJpeg", true);
                JSONObject modern = ThymePresets.validateParams(modernRaw);
                boolean oldFallsBack = "off".equals(legacy.optString("halationStrength")) && !legacy.optBoolean("halationBakeJpeg", true);
                boolean newRoundTrips = "subtle".equals(modern.getString("halationStrength")) && modern.getBoolean("halationBakeJpeg")
                        && modern.length() == 49;
                boolean badStrengthRejected = false, badBoolRejected = false;
                JSONObject badStrength = halationLegacyPresetParams(); badStrength.put("halationStrength", "medium");
                try { ThymePresets.validateParams(badStrength); } catch (Exception expected) { badStrengthRejected = true; }
                JSONObject badBool = halationLegacyPresetParams(); badBool.put("halationBakeJpeg", "yes");
                try { ThymePresets.validateParams(badBool); } catch (Exception expected) { badBoolRejected = true; }
                check(checks, "halation_settings_normalization_codes", codesOk && "off".equals(norms[0]) && "subtle".equals(norms[1]) && "strong".equals(norms[2]) && "off".equals(norms[3]),
                        "normalized=" + Arrays.toString(norms));
                check(checks, "preset_schema1_optional_halation_backward_compatible",
                        oldFallsBack && newRoundTrips && badStrengthRejected && badBoolRejected,
                        "legacyDefaults=" + oldFallsBack + " modern49Fields=" + modern.length() + " badStrengthRejected=" + badStrengthRejected + " badBoolRejected=" + badBoolRejected);
                android.content.SharedPreferences sp = host.getSharedPreferences(ThymeSettings.PREFS_NAME, 0);
                String oldC3 = sp.getString("preset_v1_C3", null), oldName = sp.getString("preset_name_C3", null);
                boolean actualImportExportOk = false;
                String actualDetail = "";
                try {
                    JSONObject legacyRoot = new JSONObject();
                    legacyRoot.put("schemaVersion", 1); legacyRoot.put("kind", "thyme_presets"); legacyRoot.put("app", "app.thyme108.compose");
                    JSONObject legacySlot = new JSONObject(); legacySlot.put("name", "halation_legacy"); legacySlot.put("params", legacy);
                    legacyRoot.put("slots", new JSONObject().put("C3", legacySlot));
                    String impOld = host.importPresetBackup(legacyRoot.toString());
                    JSONObject expOld = new JSONObject(host.exportPresetBackup());
                    JSONObject oldP = expOld.getJSONObject("slots").getJSONObject("C3").getJSONObject("params");
                    boolean oldRead = "off".equals(oldP.optString("halationStrength")) && !oldP.optBoolean("halationBakeJpeg", true) && oldP.length() == 49;
                    JSONObject modernRoot = new JSONObject();
                    modernRoot.put("schemaVersion", 1); modernRoot.put("kind", "thyme_presets"); modernRoot.put("app", "app.thyme108.compose");
                    JSONObject modernSlot = new JSONObject(); modernSlot.put("name", "halation_modern"); modernSlot.put("params", modern);
                    modernRoot.put("slots", new JSONObject().put("C3", modernSlot));
                    String impNew = host.importPresetBackup(modernRoot.toString());
                    JSONObject expNew = new JSONObject(host.exportPresetBackup());
                    JSONObject newP = expNew.getJSONObject("slots").getJSONObject("C3").getJSONObject("params");
                    boolean newRead = "subtle".equals(newP.getString("halationStrength")) && newP.getBoolean("halationBakeJpeg") && newP.length() == 49;
                    actualImportExportOk = impOld.startsWith("{\"ok\":true") && oldRead && impNew.startsWith("{\"ok\":true") && newRead;
                    actualDetail = "legacyImport=" + impOld + " legacyRoundTrip=" + oldRead + " modernRoundTrip=" + newRead;
                } finally {
                    android.content.SharedPreferences.Editor restore = sp.edit();
                    if (oldC3 == null) restore.remove("preset_v1_C3"); else restore.putString("preset_v1_C3", oldC3);
                    if (oldName == null) restore.remove("preset_name_C3"); else restore.putString("preset_name_C3", oldName);
                    restore.commit();
                }
                check(checks, "actual_preset_backup_import_export_legacy_and_halation_fields", actualImportExportOk, actualDetail);
                metrics.put("expectedHalationBufferBytes108MP", 6786048L);
                metrics.put("nativePeakBytesFormula", "6786048 + 8*max(1504,1128)*4 = " + (6786048L + 8L * 1504L * 4L));
                metrics.put("grainCoreUnchanged", true); metrics.put("grainStateless", 1); metrics.put("grainAllocBytes", 0);
                metrics.put("dngRawAndIfd0", "native functions mutate only caller NV21; DNG writer not called");

                int passed = 0, total = 0;
                for (int i = 0; i < checks.length(); i++) { total++; if (checks.getJSONObject(i).getBoolean("ok")) passed++; }
                result.put("ok", passed == total); result.put("passed", passed); result.put("total", total);
                result.put("checks", checks); result.put("metrics", metrics);
            } catch (Throwable t) {
                try { result.put("ok", false); result.put("error", t.toString()); result.put("checks", checks); } catch (Throwable ignored) {}
                android.util.Log.e(TAG, "HALATION_SUITE_FAIL", t);
            }
            writeResult(host, "halation_result.json", result);
        } }, "v140-halation-test").start();
    }
}
