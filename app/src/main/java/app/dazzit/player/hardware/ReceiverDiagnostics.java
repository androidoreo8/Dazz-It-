package app.dazzit.player.hardware;

/** One per output loop. Drivers and ring supply cumulative readings, not deltas.
 * A starved ring is observable but does not identify which upstream stage stalled.
 */
final class ReceiverDiagnostics {
    int bufferStarvations;
    int audioTrackUnderruns;
    int usbUnderruns;
    int sequenceGaps;
    long longestPacketGapMs;
    long lastRecoveryMs = -1;
    private boolean waiting;
    private long emptyAtNs;
    private long epoch;
    private boolean dirty;

    // Called only for a non-EOF empty drain after priming. Startup is not recovery.
    void empty(long nowNs, long generation) {
        if (!waiting || epoch != generation) {
            waiting = true;
            epoch = generation;
            emptyAtNs = nowNs;
            dirty = true;
        }
    }

    boolean waitingForData() { return waiting; }

    void data(long nowNs, long generation) {
        if (!waiting) return;
        waiting = false;
        dirty = true;
        if (epoch == generation) {
            lastRecoveryMs = Math.max(0L, nowNs - emptyAtNs) / 1_000_000L;
        }
    }

    // A retired USB sink may no longer be readable after fallback to AudioTrack.
    void rememberUsb(int count) {
        if (count > usbUnderruns) {
            usbUnderruns = count;
            dirty = true;
        }
    }

    boolean sample(int ring, int track, int usb, int gaps, long gapMs) {
        rememberUsb(usb);
        boolean changed = dirty || ring != bufferStarvations ||
                track != audioTrackUnderruns ||
                gaps != sequenceGaps;
        bufferStarvations = ring;
        audioTrackUnderruns = track;
        sequenceGaps = gaps;
        longestPacketGapMs = gapMs;
        dirty = false;
        return changed;
    }

    int outputUnderruns() { return audioTrackUnderruns + usbUnderruns; }

    @Override public String toString() {
        return "ring=" + bufferStarvations + " audioTrack=" + audioTrackUnderruns +
                " usb=" + usbUnderruns + " sequenceGaps=" + sequenceGaps +
                " longestPacketGapMs=" + longestPacketGapMs +
                " recovering=" + waiting +
                " lastRecoveryMs=" + (lastRecoveryMs < 0 ? "unknown" : Long.toString(lastRecoveryMs));
    }
}
