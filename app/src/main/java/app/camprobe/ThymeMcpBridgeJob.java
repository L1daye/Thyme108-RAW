package app.camprobe;

import org.json.JSONArray;
import org.json.JSONObject;

/** Lightweight in-memory capture job model owned and mutated only on MainActivity's UI thread. */
final class ThymeMcpBridgeJob {
    final String jobId;
    final String mode;
    final String rawComputeMode;
    final boolean sof3;
    final boolean stack;
    final int plannedFrames;
    final long startedElapsedMs;
    final long createdAtMs;

    String status = "running";
    String phase = "starting";
    int frameIndex = 1;
    int frameTotal;
    long elapsedMs = 0L;
    final JSONArray savedFiles = new JSONArray();
    long bytes = 0L;
    String error = "";
    boolean cancelRequested = false;
    boolean savedObserved = false;
    boolean startedObserved = false;

    ThymeMcpBridgeJob(String jobId, String mode, String rawComputeMode, boolean sof3,
                      boolean stack, int plannedFrames, long startedElapsedMs, long createdAtMs) {
        this.jobId = jobId;
        this.mode = mode;
        this.rawComputeMode = rawComputeMode;
        this.sof3 = sof3;
        this.stack = stack;
        this.plannedFrames = plannedFrames;
        this.frameTotal = plannedFrames;
        this.startedElapsedMs = startedElapsedMs;
        this.createdAtMs = createdAtMs;
    }

    JSONObject toJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("jobId", jobId);
            o.put("status", status);
            o.put("phase", phase);
            o.put("frameIndex", frameIndex);
            o.put("frameTotal", frameTotal);
            o.put("elapsedMs", elapsedMs);
            o.put("savedFiles", savedFiles);
            o.put("savedFileCount", savedFiles.length());
            o.put("bytes", bytes);
            o.put("error", error == null || error.isEmpty() ? JSONObject.NULL : error);
            o.put("mode", mode);
            o.put("rawComputeMode", rawComputeMode);
            o.put("sof3", sof3);
            o.put("plannedFrames", plannedFrames);
            o.put("stack", stack);
            o.put("createdAtMs", createdAtMs);
        } catch (Throwable ignored) {}
        return o;
    }
}
