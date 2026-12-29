package app.thyme108.compose.bridge;

/**
 * CameraBridge — the pure-Java contract between the Thyme108 Compose UI and the camera engine.
 *
 * <p>This is the Phase 0 Appendix A cut, carried over verbatim: the original 48
 * {@code @JavascriptInterface} methods that used to live on MainActivity.NativeApi, with the
 * same names, parameter lists and return types (the legacy @JavascriptInterface annotation is dropped).
 * The interface is deliberately free of any Android, AndroidX or Kotlin type; it uses only
 * the Java language and java.lang types so that Phase 2 can implement it in the existing
 * MainActivity without dragging UI framework types into the contract layer.
 *
 * <p>The single state payload is {@link #poll()}: the 193-field snapshot JSON that
 * {@code snapshot().toString()} produced. Field names are a compatibility contract and must
 * not be renamed. The original 8 groups below sum to 48 method signatures:
 * state_query 6 + lifecycle_preview 9 + capture_modes 7 + white_balance 4 +
 * auto_exposure 4 + presets 9 + ui_forward 6 + param_setting 3 = 48.
 *
 * <p>v1.1.0 Batch A appends additive look-library and filter-strip methods after those groups;
 * the original 48 signatures remain unchanged. URIs cross this pure-Java boundary as strings.
 *
 * <p>Implementation rule for Phase 2: {@code public final class NativeApi implements CameraBridge}
 * stays inside MainActivity and keeps posting every call to the UI thread. The Compose UI holds
 * only a CameraBridge reference — never MainActivity private fields, reflection or a browser instance.
 */
public interface CameraBridge {

    // =====================================================================================
    // state_query — 6 methods: read-only state queries
    // =====================================================================================

    /**
     * Returns the full camera state snapshot as the 193-field JSON payload
     * (formerly {@code snapshot().toString()}).
     */
    String poll();

    /** Returns the latest histogram payload: base64 histogram data plus sequence. */
    String histogram();

    /** Returns the latest post-capture RAW16 statistics JSON. */
    String rawStats();

    /** Returns the preview-look probe JSON. */
    String lookProbe();

    /** Returns the in-memory capture record list JSON. */
    String captureRecords();

    /** Returns the quick-review descriptor JSON for the last capture. */
    String quickReviewInfo();

    // =====================================================================================
    // lifecycle_preview — 9 methods: preview lifecycle and view helpers
    // =====================================================================================

    /** Signals that the first preview frame is available (first-frame lifecycle hand-off). */
    void webFirstFrame();

    /** Reports a monitor draw measurement: {@code kind} identifies the monitor, {@code ms} its cost. */
    void monitorDraw(String kind, double ms);

    /** Sets the MF loupe state: {@code active} is the serialized on/off mode. */
    void loupe(String active);

    /** Cycles the histogram mode 0 -> 1 -> 2 (HISTOGRAM -> RGB HIST -> WAVEFORM). */
    void histNext();

    /** Fires a haptic dial tick; {@code major} = 1 selects the stronger tick. */
    void hapticDial(int major);

    /** Cancels a pending tripod-stability wait. */
    void tripodCancel();

    /** Opens the thumbnail / last-capture preview. */
    void thumbnail();

    /** Opens the post-capture quick review. */
    void openQuickReview();

    /** Opens the SAF picker for importing a .cube look file. */
    void importLookCubeSaf();

    // =====================================================================================
    // capture_modes — 7 methods: AEB, focus bracket, raw-compute mode control
    // =====================================================================================

    /** Arms an AEB burst: exposure step in EV and whether the mode is armed. */
    void aeb(int stepEv, boolean armed);

    /** Configures an AEB burst: frame count, step in tenths of EV, armed state. */
    void aebConfig(int count, int stepTenths, boolean armed);

    /** Cancels the current AEB burst and restores the previous exposure state. */
    void aebCancel();

    /** Configures a focus bracket: shot count, diopter step, direction, armed state. */
    void focusBracketConfig(int shots, double step, String direction, boolean armed);

    /** Cancels the current focus bracket. */
    void focusBracketCancel();

    /** Configures a raw-compute mode: mode name and frame count. */
    void rawComputeConfig(String mode, int frames);

    /** Cancels the current raw-compute job. */
    void rawComputeCancel();

    // =====================================================================================
    // white_balance — 4 methods: manual white balance and grey-card sampling
    // =====================================================================================

    /** Sets white balance: mode plus kelvin and tint values. */
    void wb(String mode, int kelvin, int tint);

    /** Enables or disables the AWB lock. */
    void awbLock(boolean on);

    /** Samples the grey card at normalized preview coordinates. */
    void wbGrayAt(float nx, float ny);

    /** Cancels the grey-card sampling. */
    void wbGrayCancel();

    // =====================================================================================
    // auto_exposure — 4 methods: AE lock, independent metering, AE point
    // =====================================================================================

    /** Enables or disables AE lock. */
    void aeLock(boolean on);

    /** Enables or disables independent AE metering at normalized coordinates. */
    void independentAe(boolean on, float nx, float ny);

    /** Sets the AE metering point at normalized preview coordinates. */
    void aePoint(float nx, float ny);

    /** Commits the pending AE point change. */
    void aeCommit();

    // =====================================================================================
    // presets — 9 methods: preset slot save / apply / reset and JSON / SAF transfer
    // =====================================================================================

    /** Saves a preset into a slot; returns the JSON result string. */
    String savePreset(String slot, String name);

    /** Applies the named preset slot; returns the JSON result string. */
    String applyPreset(String slot);

    /** Resets a preset slot; returns the JSON result string. */
    String resetPreset(String slot);

    /** Exports all presets as a JSON string. */
    String exportPresets();

    /** Imports presets from a JSON string. */
    String importPresets(String json);

    /** Exports the preset backup to an app-external file; returns the JSON result string. */
    String exportPresetFile();

    /** Imports the preset backup from an app-external file; returns the JSON result string. */
    String importPresetFile();

    /** Opens the SAF picker to export presets. */
    void exportPresetsSaf();

    /** Opens the SAF picker to import presets. */
    void importPresetsSaf();

    // =====================================================================================
    // ui_forward — 6 methods: top-level UI forwards to the camera engine
    // =====================================================================================

    /** Forward: shutter button press. */
    void shutter();

    /** Forward: master switch. */
    void master();

    /** Forward: flash mode button. */
    void flash();

    /** Forward: metering mode button. */
    void meter();

    /** Forward: focus request at design-space coordinates. */
    void focus(float designX, float designPageY);

    /** Forward: RAW action. */
    void raw();

    // =====================================================================================
    // param_setting — 3 methods: parameter and setting writes
    // =====================================================================================

    /** Sets a named parameter to an integer value. */
    void setParam(String kind, int value);

    /** Resets a named parameter to its default. */
    void resetParam(String kind);

    /** Writes a named setting value. */
    void setting(String key, String value);

    // =====================================================================================
    // v1.1.0 Batch A additive contract: filter strip and multi-.cube library (not part of 48)
    // =====================================================================================

    /** Opt-in on-demand ungraded filter-strip sampling; false is the zero-extra-work default. */
    void setFilterStripActive(boolean active);

    /** JSON state for the single-source ungraded 144px thumbnail (active, seq, cadence, zero extra reads). */
    String filterStripState();

    /** Lists the persistent files/luts library as JSON. */
    String listLuts();

    /** Strictly validates and imports a .cube from a content/file URI string; success selects it. */
    String importLutFromUri(String uri, String optionalName);

    /** Renames a library display name (control characters and >96 chars are rejected). */
    String renameLut(String id, String name);

    /** Flips favorite and persists manifest.json. */
    String toggleFavoriteLut(String id);

    /** Moves one LUT to a zero-based order index and renumbers all entries. */
    String moveLutOrder(String id, int newIndex);

    /** Reorders by a JSON array of all ids (comma-separated ids also accepted for debug callers). */
    String reorderLuts(String orderedIdsJson);

    /** Deletes one LUT; deleting active_lut_id also clears it and falls back to look=off. */
    String deleteLut(String id);

    /** Selects a library LUT, persists active_lut_id and activates look=custom preview. */
    String selectLut(String id);

    /** v1.2.0 additive: selects the mono108 linear optical filter (neutral/yellow/orange/red/green). */
    void rawMonoFilterConfig(String filter);
}
