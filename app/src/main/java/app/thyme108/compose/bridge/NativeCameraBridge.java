package app.thyme108.compose.bridge;

import app.camprobe.ComposeCameraActivity;

/**
 * NativeCameraBridge — Phase 2 implementation of the pure-Java CameraBridge contract.
 *
 * Delegates every call to the Compose camerae host (ComposeCameraActivity) which extends the
 * original Camera2 engine (app.camprobe.LegacyActivity). No embedded browser exists in this path.
 */
public final class NativeCameraBridge implements CameraBridge {
    private final ComposeCameraActivity host;

    public NativeCameraBridge(ComposeCameraActivity host) {
        this.host = host;
    }

    // ---- state_query (6) ----
    @Override public String poll() { return host.pollSnapshotJson(); }
    @Override public String histogram() { return host.histogramJson(); }
    @Override public String rawStats() { return host.rawStatsJson(); }
    @Override public String lookProbe() { return host.lookProbe(); }
    @Override public String captureRecords() { return host.captureRecords(); }
    @Override public String quickReviewInfo() { return host.quickReviewInfo(); }

    // ---- lifecycle_preview (9) ----
    @Override public void webFirstFrame() { /* no browser in Phase 2: no-op */ }
    @Override public void monitorDraw(String kind, double ms) { host.monitorDraw(kind, ms); }
    @Override public void loupe(String active) { host.loupe(active); }
    @Override public void histNext() { host.histNext(); }
    @Override public void hapticDial(int major) { host.hapticDial(major); }
    @Override public void tripodCancel() { host.tripodCancel(); }
    @Override public void thumbnail() { host.thumbnail(); }
    @Override public void openQuickReview() { host.openQuickReview(); }
    @Override public void importLookCubeSaf() { host.importLookCubeSaf(); }

    // ---- capture_modes (7) ----
    @Override public void aeb(int stepEv, boolean armed) { host.aeb(stepEv, armed); }
    @Override public void aebConfig(int count, int stepTenths, boolean armed) { host.aebConfig(count, stepTenths, armed); }
    @Override public void aebCancel() { host.aebCancel(); }
    @Override public void focusBracketConfig(int shots, double step, String direction, boolean armed) { host.focusBracketConfig(shots, step, direction, armed); }
    @Override public void focusBracketCancel() { host.focusBracketCancel(); }
    @Override public void rawComputeConfig(String mode, int frames) { host.rawComputeConfig(mode, frames); }
    @Override public void rawComputeCancel() { host.rawComputeCancel(); }

    // ---- white_balance (4) ----
    @Override public void wb(String mode, int kelvin, int tint) { host.wb(mode, kelvin, tint); }
    @Override public void awbLock(boolean on) { host.awbLock(on); }
    @Override public void wbGrayAt(float nx, float ny) { host.wbGrayAt(nx, ny); }
    @Override public void wbGrayCancel() { host.wbGrayCancel(); }

    // ---- auto_exposure (4) ----
    @Override public void aeLock(boolean on) { host.aeLock(on); }
    @Override public void independentAe(boolean on, float nx, float ny) { host.independentAe(on, nx, ny); }
    @Override public void aePoint(float nx, float ny) { host.aePoint(nx, ny); }
    @Override public void aeCommit() { host.aeCommit(); }

    // ---- presets (9) ----
    @Override public String savePreset(String slot, String name) { return host.savePreset(slot, name); }
    @Override public String applyPreset(String slot) { return host.applyPreset(slot); }
    @Override public String resetPreset(String slot) { return host.resetPreset(slot); }
    @Override public String exportPresets() { return host.exportPresets(); }
    @Override public String importPresets(String json) { return host.importPresets(json); }
    @Override public String exportPresetFile() { return host.exportPresetFile(); }
    @Override public String importPresetFile() { return host.importPresetFile(); }
    @Override public void exportPresetsSaf() { host.exportPresetsSaf(); }
    @Override public void importPresetsSaf() { host.importPresetsSaf(); }

    // ---- ui_forward (6) ----
    @Override public void shutter() { host.shutter(); }
    @Override public void master() { host.master(); }
    @Override public void flash() { host.flash(); }
    @Override public void meter() { host.meter(); }
    @Override public void focus(float designX, float designPageY) { host.focus(designX, designPageY); }
    @Override public void raw() { host.raw(); }

    // ---- param_setting (3) ----
    @Override public void setParam(String kind, int value) { host.setParam(kind, value); }
    @Override public void resetParam(String kind) { host.resetParam(kind); }
    @Override public void setting(String key, String value) { host.setting(key, value); }

    // ---- v1.1.0 Batch A additive contract ----
    @Override public void setFilterStripActive(boolean active) { host.setFilterStripActive(active); }
    @Override public String filterStripState() { return host.filterStripState(); }
    @Override public String listLuts() { return host.listLuts(); }
    @Override public String importLutFromUri(String uri, String optionalName) { return host.importLutFromUri(uri, optionalName); }
    @Override public String renameLut(String id, String name) { return host.renameLut(id, name); }
    @Override public String toggleFavoriteLut(String id) { return host.toggleFavoriteLut(id); }
    @Override public String moveLutOrder(String id, int newIndex) { return host.moveLutOrder(id, newIndex); }
    @Override public String reorderLuts(String orderedIdsJson) { return host.reorderLuts(orderedIdsJson); }
    @Override public String deleteLut(String id) { return host.deleteLut(id); }
    @Override public String selectLut(String id) { return host.selectLut(id); }
    @Override public void rawMonoFilterConfig(String filter) { host.rawMonoFilterConfig(filter); }

    /** Batch B concrete helper: latest ungraded 144x144 single-source strip thumbnail (read-only; do not recycle). */
    public android.graphics.Bitmap filterStripBaseBitmap() { return host.filterStripBaseBitmap(); }

    /** Batch B concrete helper: new small graded preview bitmap for a built-in look or the current .cube. */
    public android.graphics.Bitmap renderFilterStripPreview(String look, int intensity) { return host.renderFilterStripPreview(look, intensity); }

    /** Batch B concrete helper: cached parsed-cube preview for one library LUT, sharing the same 144px base. */
    public android.graphics.Bitmap renderLutStripPreview(String lutId, int intensity) { return host.renderLutStripPreview(lutId, intensity); }
}
