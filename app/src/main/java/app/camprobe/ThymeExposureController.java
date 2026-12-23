package app.camprobe;

/**
 * Pure-Java exposure supervisor for v0.9.13 batch 2.
 *
 * It never changes the user's manual ISO/shutter fields. While the hardware AE is allowed
 * to be overridden it holds one equivalent (ISO, exposure-time) pair and emits Camera2
 * AE_OFF requests. The same pair is read by preview and still requests so the B2 RAW
 * capture inherits the clamped shutter/ISO.
 */
final class ThymeExposureController {
    static final double TARGET_MEAN_Y = 142.0;
    static final double ETTR_CENTER_Y = 235.0;
    static final double ETTR_DEADBAND_Y = 7.0;
    static final double ETTR_LUMA_PER_EV = 24.0;
    static final double ETTR_TRIM_Y_PER_EV = 6.0;
    static final double ETTR_TRIM_MIN_CENTER = 221.0;
    static final double ETTR_TRIM_MAX_CENTER = 247.0;
    static final long PREVIEW_MAX_EXPOSURE_NS = 100000000L;
    static final long ADJUST_INTERVAL_MS = 360L;
    static final long ETTR_INTERVAL_MS = 420L;
    static final long REENGAGE_COOLDOWN_MS = 1200L;
    static final long AUTO_SETTLE_MS = 450L;
    static final double SMOOTH_ALPHA = 0.35;
    static final double HYSTERESIS_EV = 1.0 / 3.0;
    static final double MAX_STEP_DOWN_EV = -1.0 / 3.0;
    static final double MAX_STEP_UP_EV = 0.25;
    static final double ISO_CLAMP_LO = 0.25, ISO_CLAMP_HI = 4.0, B_CLAMP_LO = 0.15, B_CLAMP_HI = 6.0;
    static final double MIN_VALID_GRAY_RATIO = 0.60;
    static final double GRAY_OVEREXPOSED = 245.0, GRAY_UNDEREXPOSED = 15.0;

    static final class Config {
        long minShutterNs;
        boolean ettrEnabled;
        int manualIso;
        long manualShutterNs;
        boolean aeLocked;
        boolean aebActive;
        boolean focusBracketActive;
        boolean rawStackActive;
        int flashMode;
        int minIso;
        int maxIso;
        long hardwareMinExpNs;
        long hardwareMaxExpNs;
        double evTrimEv;
    }

    static final class Actual {
        int iso;
        long expNs;
        int aeMode;
        long frameSeq;
        boolean valid;
    }

    static final class Stats {
        double meanLin;
        double p990;
        double p995;
        boolean valid;
    }

    static final class Request {
        final int iso;
        final long expNs;
        final boolean ettr;
        final boolean minShutter;
        final boolean ceilingFallback;
        Request(int iso, long expNs, boolean ettr, boolean minShutter, boolean ceilingFallback) {
            this.iso = iso; this.expNs = expNs; this.ettr = ettr; this.minShutter = minShutter; this.ceilingFallback = ceilingFallback;
        }
    }

    static final class Update {
        final Request request;
        final boolean changed;
        final String action;
        Update(Request request, boolean changed, String action) {
            this.request = request; this.changed = changed; this.action = action;
        }
    }

    private boolean engaged = false;
    private boolean ettrEngaged = false;
    private boolean minConstraint = false;
    private boolean ceilingFallback = false;
    private double iso = 0.0;
    private long expNs = 0L;
    private double baseIso = 0.0;
    private long baseExpNs = 0L;
    private long lastAdjustAtMs = 0L;
    private long lastAdjustFrame = -1L;
    private long lastReleaseAtMs = -100000L;
    private long eligibleSinceMs = 0L, settleUntilMs = 0L;
    private boolean lastMinEligible = false, lastEttrEligible = false;
    private boolean smoothInit = false;
    private double smoothMeanLin = 0.0, smoothP995 = 0.0, smoothP990 = 0.0;
    private double minTargetMeanLin = 0.0;
    private long lastMinNs = -1L;
    private boolean lastEttr = false;
    private int lastManualIso = -1;
    private long lastManualShutterNs = -1L;
    private String minStatus = "off", ettrStatus = "off", ettrReason = "disabled";
    private String lastReason = "init";
    private String lastAction = "none";
    private long lastChangeAtMs = 0L;
    private long stateVersion = 0L;

    private static double clamp(double v, double lo, double hi) { return Math.max(lo, Math.min(hi, v)); }
    private static long clampLong(long v, long lo, long hi) { return Math.max(lo, Math.min(hi, v)); }
    private static long previewMax(Config c) { return Math.min(PREVIEW_MAX_EXPOSURE_NS, Math.max(c.hardwareMinExpNs, c.hardwareMaxExpNs)); }

    private void syncConfig(Config c, long nowMs) {
        if (lastMinNs != c.minShutterNs || lastEttr != c.ettrEnabled || lastManualIso != c.manualIso || lastManualShutterNs != c.manualShutterNs) {
            boolean manualChanged = lastManualIso != c.manualIso || lastManualShutterNs != c.manualShutterNs;
            if (engaged) { lastReason = "config_changed"; lastReleaseAtMs = nowMs; }
            engaged = false; ettrEngaged = false; minConstraint = false; ceilingFallback = false; smoothInit = false;
            if (manualChanged) settleUntilMs = nowMs + AUTO_SETTLE_MS;
            lastMinNs = c.minShutterNs; lastEttr = c.ettrEnabled; lastManualIso = c.manualIso; lastManualShutterNs = c.manualShutterNs;
        }
    }

    private boolean flashOwnsAe(Config c) { return c.flashMode == 1 || c.flashMode == 2; }
    private boolean minEligible(Config c) {
        return c.minShutterNs > 0L && c.manualIso == 0 && c.manualShutterNs == 0L && !c.aeLocked && !c.aebActive && !c.focusBracketActive && !c.rawStackActive && !flashOwnsAe(c);
    }
    private boolean ettrEligible(Config c) {
        return c.ettrEnabled && !c.aeLocked && !c.aebActive && !c.focusBracketActive && !c.rawStackActive && !flashOwnsAe(c) && (c.manualIso == 0 || c.manualShutterNs == 0L);
    }

    private void updateStatuses(Config c) {
        if (c.minShutterNs <= 0L) minStatus = "off";
        else if (c.focusBracketActive) minStatus = "yielded_focus_bracket";
        else if (c.rawStackActive) minStatus = "yielded_raw_stack";
        else if (c.manualIso > 0 || c.manualShutterNs > 0L) minStatus = "yielded_manual";
        else if (c.aeLocked) minStatus = "yielded_ae_l";
        else if (c.aebActive) minStatus = "yielded_aeb";
        else if (flashOwnsAe(c)) minStatus = "yielded_flash";
        else minStatus = "active";

        if (!c.ettrEnabled) { ettrStatus = "off"; ettrReason = "disabled"; }
        else if (c.focusBracketActive) { ettrStatus = "suspended"; ettrReason = "focus_bracket"; }
        else if (c.rawStackActive) { ettrStatus = "suspended"; ettrReason = "raw_stack"; }
        else if (c.aeLocked) { ettrStatus = "suspended"; ettrReason = "ae_l"; }
        else if (c.aebActive) { ettrStatus = "suspended"; ettrReason = "aeb"; }
        else if (flashOwnsAe(c)) { ettrStatus = "suspended"; ettrReason = "flash_ae"; }
        else if (c.manualIso > 0 && c.manualShutterNs > 0L) { ettrStatus = "suspended"; ettrReason = "full_manual"; }
        else { ettrStatus = "active"; ettrReason = ettrEngaged ? "servo" : "waiting_frames"; }
    }

    private Request request() {
        if (!engaged) return null;
        return new Request((int) Math.round(iso), expNs, ettrEngaged, minConstraint, ceilingFallback);
    }

    private void release(String reason, long nowMs) {
        if (engaged) { lastReleaseAtMs = nowMs; lastChangeAtMs = nowMs; stateVersion++; }
        engaged = false; ettrEngaged = false; minConstraint = false; ceilingFallback = false; smoothInit = false;
        lastReason = reason;
    }

    /** Read by applyParams on every preview/still request. Invalid configuration yields null immediately. */
    synchronized Request snapshotForApply(Config c, long nowMs) {
        syncConfig(c, nowMs);
        updateStatuses(c);
        if (!minEligible(c) && !ettrEligible(c)) {
            if (engaged) release("yield", nowMs);
            return null;
        }
        return request();
    }

    synchronized long requestedExpNsOr(long fallbackNs) {
        return engaged ? expNs : fallbackNs;
    }

    /** Called from the camera worker for each shared preview frame (~11.7 Hz). */
    synchronized Update onTick(Config c, Actual a, Stats s, long nowMs) {
        syncConfig(c, nowMs);
        updateStatuses(c);
        boolean me = minEligible(c), ee = ettrEligible(c);
        if ((me && !lastMinEligible) || (ee && !lastEttrEligible)) eligibleSinceMs = nowMs;
        lastMinEligible = me; lastEttrEligible = ee;
        if (!me && !ee) {
            boolean was = engaged;
            if (was) release("not_eligible", nowMs);
            lastAction = was ? "release" : "none";
            return new Update(null, was, lastAction);
        }
        if (a == null || !a.valid || a.iso <= 0 || a.expNs <= 0L) {
            return new Update(request(), false, "waiting_result");
        }
        if (!engaged && (nowMs - eligibleSinceMs < AUTO_SETTLE_MS || nowMs < settleUntilMs)) {
            return new Update(null, false, "waiting_auto_settle");
        }

        if (ee && !ettrEngaged) {
            engaged = true; ettrEngaged = true; minConstraint = me;
            iso = a.iso; expNs = a.expNs;
            if (c.manualIso > 0) iso = c.manualIso;
            if (c.manualShutterNs > 0L) expNs = c.manualShutterNs;
            iso = clamp(iso, c.minIso, c.maxIso);
            expNs = c.manualShutterNs > 0L
                    ? clampLong(expNs, c.hardwareMinExpNs, c.hardwareMaxExpNs)
                    : clampLong(expNs, c.hardwareMinExpNs, previewMax(c));
            ceilingFallback = false;
            if (minConstraint) applyMinShutterConstraint(c);
            baseIso = iso; baseExpNs = expNs;
            smoothInit = false; lastAdjustAtMs = nowMs; lastAdjustFrame = a.frameSeq;
            lastReason = minConstraint ? "ettr_plus_min_shutter" : "ettr_engage";
            lastAction = "engage_ettr"; lastChangeAtMs = nowMs; stateVersion++;
            return new Update(request(), true, lastAction);
        }

        if (!ee && me && !engaged) {
            if (nowMs - lastReleaseAtMs < REENGAGE_COOLDOWN_MS) {
                return new Update(null, false, "cooldown");
            }
            if (a.aeMode == 0 || a.expNs <= c.minShutterNs) {
                return new Update(null, false, "auto_within_floor");
            }
            engaged = true; ettrEngaged = false; minConstraint = true;
            iso = a.iso; expNs = a.expNs;
            // Preserve the hardware AE's converged scene brightness at the moment of takeover.
            // Later servo corrections keep that level while the shutter stays at/below the floor.
            minTargetMeanLin = (s != null && s.valid && s.meanLin > 0.0) ? s.meanLin : srgbLinear((float) TARGET_MEAN_Y);
            applyMinShutterConstraint(c);
            baseIso = iso; baseExpNs = expNs;
            smoothInit = false; lastAdjustAtMs = nowMs; lastAdjustFrame = a.frameSeq;
            lastReason = ceilingFallback ? "min_shutter_ceiling_fallback" : "min_shutter_engage";
            lastAction = ceilingFallback ? "engage_min_ceiling_fallback" : "engage_min_shutter";
            lastChangeAtMs = nowMs; stateVersion++;
            return new Update(request(), true, lastAction);
        }

        if (!ee && engaged && !ettrEngaged && !me) {
            release("yield", nowMs);
            return new Update(null, true, "release");
        }
        if (ee && engaged && !ettrEngaged) { // ETTR became active while min-only was engaged
            release("ettr_takeover", nowMs);
            return new Update(null, true, "release");
        }

        if (!s.valid || s.meanLin <= 0.0) return new Update(request(), false, "waiting_stats");
        long interval = ettrEngaged ? ETTR_INTERVAL_MS : ADJUST_INTERVAL_MS;
        if (nowMs - lastAdjustAtMs < interval) return new Update(request(), false, "throttle");
        if (a.frameSeq <= lastAdjustFrame + 1L) return new Update(request(), false, "settle");

        if (!smoothInit) {
            smoothMeanLin = s.meanLin; smoothP995 = s.p995; smoothP990 = s.p990; smoothInit = true;
        } else {
            smoothMeanLin += (s.meanLin - smoothMeanLin) * SMOOTH_ALPHA;
            smoothP995 += (s.p995 - smoothP995) * SMOOTH_ALPHA;
            smoothP990 += (s.p990 - smoothP990) * SMOOTH_ALPHA;
        }
        lastAdjustAtMs = nowMs; lastAdjustFrame = a.frameSeq;

        double deltaEv;
        if (ettrEngaged) {
            double center = ettrCenter(c.evTrimEv);
            double low = center - ETTR_DEADBAND_Y, high = center + ETTR_DEADBAND_Y;
            if (smoothP995 >= low && smoothP995 <= high) {
                lastAction = "ettr_deadband";
                return new Update(request(), false, lastAction);
            }
            deltaEv = clamp((center - smoothP995) / ETTR_LUMA_PER_EV, MAX_STEP_DOWN_EV, MAX_STEP_UP_EV);
        } else {
            double targetLin = minTargetMeanLin > 0.0 ? minTargetMeanLin : srgbLinear((float) TARGET_MEAN_Y);
            double errEv = Math.log(Math.max(1e-8, targetLin) / Math.max(1e-8, smoothMeanLin)) / Math.log(2.0);
            if (Math.abs(errEv) < 0.04) {
                lastAction = "min_shutter_deadband";
                return new Update(request(), false, lastAction);
            }
            deltaEv = clamp(errEv, MAX_STEP_DOWN_EV, MAX_STEP_UP_EV);
        }
        boolean moved = applyDelta(deltaEv, c);
        if (minConstraint) {
            boolean over = expNs > c.minShutterNs + 200L;
            if (over != ceilingFallback) ceilingFallback = over;
        } else ceilingFallback = false;
        lastAction = moved ? (ettrEngaged ? "ettr_adjust" : "min_shutter_adjust") : "at_limit";
        if (moved) { lastChangeAtMs = nowMs; stateVersion++; }

        // min_shutter-only hands control back to hardware AE once the required shutter is at
        // least 1/3 EV faster than the configured cap at minimum ISO. The cooldown is a
        // second guard against threshold chatter when the scene brightens.
        if (!ettrEngaged && minConstraint && !ceilingFallback
                && iso <= c.minIso + 0.5
                && expNs <= Math.round(c.minShutterNs / Math.pow(2.0, HYSTERESIS_EV))) {
            release("auto_recovered_hysteresis", nowMs);
            lastAction = "release_hysteresis";
            return new Update(null, true, lastAction);
        }
        return new Update(request(), moved, lastAction);
    }

    static double ettrCenter(double trimEv) {
        return clamp(ETTR_CENTER_Y + trimEv * ETTR_TRIM_Y_PER_EV, ETTR_TRIM_MIN_CENTER, ETTR_TRIM_MAX_CENTER);
    }

    private void applyMinShutterConstraint(Config c) {
        if (expNs <= c.minShutterNs) { ceilingFallback = false; return; }
        double origIso = iso;
        long origExp = expNs;
        double reqIso = origIso * (double) origExp / (double) c.minShutterNs;
        if (reqIso <= c.maxIso) {
            iso = clamp(reqIso, c.minIso, c.maxIso);
            expNs = c.minShutterNs;
            ceilingFallback = false;
        } else {
            iso = c.maxIso;
            long longer = Math.round(origIso * (double) origExp / (double) c.maxIso);
            expNs = clampLong(longer, c.hardwareMinExpNs, previewMax(c));
            ceilingFallback = expNs > c.minShutterNs + 200L;
        }
    }

    private boolean applyDelta(double deltaEv, Config c) {
        if (deltaEv == 0.0 || Double.isNaN(deltaEv)) return false;
        double oldIso = iso; long oldExp = expNs;
        double f = Math.pow(2.0, deltaEv);
        boolean autoIso = c.manualIso == 0;
        boolean autoShutter = c.manualShutterNs == 0L;
        long pMax = previewMax(c);
        if (deltaEv < 0.0) {
            if (autoIso && autoShutter) {
                double nextIso = Math.max(c.minIso, iso * f);
                double usedIso = nextIso / iso;
                double remain = f / usedIso;
                iso = nextIso;
                expNs = clampLong(Math.round(expNs * remain), c.hardwareMinExpNs, pMax);
            } else if (autoIso) {
                iso = clamp(iso * f, c.minIso, c.maxIso);
            } else if (autoShutter) {
                expNs = clampLong(Math.round(expNs * f), c.hardwareMinExpNs, pMax);
            }
        } else {
            if (autoIso && autoShutter) {
                long expCeiling = (minConstraint && expNs <= c.minShutterNs + 200L) ? c.minShutterNs : pMax;
                expCeiling = clampLong(expCeiling, c.hardwareMinExpNs, pMax);
                long nextExp = Math.max(expNs, Math.min(expCeiling, Math.round(expNs * f)));
                double usedExp = (double) nextExp / (double) expNs;
                double remain = f / usedExp;
                expNs = nextExp;
                double nextIso = Math.min(c.maxIso, iso * remain);
                double usedIso = nextIso / iso;
                iso = nextIso;
                double remain2 = remain / usedIso;
                if (minConstraint && remain2 > 1.000001 && iso >= c.maxIso - 0.01 && expNs <= c.minShutterNs + 200L) {
                    long fallbackExp = clampLong(Math.round(expNs * remain2), expNs, pMax);
                    expNs = fallbackExp;
                }
            } else if (autoIso) {
                iso = clamp(iso * f, c.minIso, c.maxIso);
            } else if (autoShutter) {
                expNs = clampLong(Math.round(expNs * f), c.hardwareMinExpNs, pMax);
            }
        }
        iso = clamp(iso, c.minIso, c.maxIso);
        expNs = clampLong(expNs, c.hardwareMinExpNs, pMax);
        return Math.abs(iso - oldIso) > 0.01 || Math.abs(expNs - oldExp) >= 1L;
    }

    static double srgbLinear(float y) {
        double s = clamp(y / 255.0, 0.0, 1.0);
        return s <= 0.04045 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
    }

    synchronized boolean isEngaged() { return engaged; }
    synchronized boolean isEttrEngaged() { return ettrEngaged; }
    synchronized boolean isMinConstraint() { return minConstraint; }
    synchronized boolean isCeilingFallback() { return ceilingFallback; }
    synchronized String getMinStatus() { return minStatus; }
    synchronized String getEttrStatus() { return ettrStatus; }
    synchronized String getEttrReason() { return ettrReason; }
    synchronized String getLastReason() { return lastReason; }
    synchronized String getLastAction() { return lastAction; }
    synchronized long getStateVersion() { return stateVersion; }
    synchronized long getLastChangeAtMs() { return lastChangeAtMs; }
    synchronized double getIso() { return iso; }
    synchronized long getExpNs() { return expNs; }
    synchronized double getAppliedEv() {
        if (!engaged || baseIso <= 0.0 || baseExpNs <= 0L) return 0.0;
        return Math.log((iso * (double) expNs) / (baseIso * (double) baseExpNs)) / Math.log(2.0);
    }
    synchronized double getSmoothP995() { return smoothInit ? smoothP995 : -1.0; }
    synchronized double getSmoothP990() { return smoothInit ? smoothP990 : -1.0; }
    synchronized double getSmoothMeanLin() { return smoothInit ? smoothMeanLin : -1.0; }
}
