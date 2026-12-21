package app.dazzit.player.hardware;

/** Synthetic counter traces. Same entry point for the JVM smoke test and JUnit. */
public final class ReceiverDiagnosticsChecks {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        runAll();
        System.out.println("PASS receiver diagnostics (synthetic counters and monotonic time)");
    }

    public static void runAll() {
        ReceiverDiagnostics d = new ReceiverDiagnostics();
        check(!d.sample(0,0,0,0,0), "startup");
        d.data(4_000_000L,0);
        check(d.lastRecoveryMs == -1, "priming is not recovery");
        check(d.sample(0,0,0,2,175), "sequence gap");
        check(d.bufferStarvations == 0 && d.outputUnderruns() == 0, "gaps are not underruns");
        d.empty(10_000_000L,0);
        d.empty(50_000_000L,0);
        d.sample(1,0,0,2,210);
        check(d.waitingForData() && d.bufferStarvations == 1 && d.outputUnderruns() == 0, "ring only");
        d.data(360_000_000L,0);
        check(d.lastRecoveryMs == 350 && d.longestPacketGapMs == 210 && d.sequenceGaps == 2,
                "first empty drain to first data, independent of gaps");
        check(d.sample(1,0,0,2,210), "recovery published");
        check(!d.sample(1,0,0,2,210), "unchanged report");
        for (int i=0; i<1000; i++) {
            d.sample(1,0,0,2,210);
            check(d.bufferStarvations == 1 && d.outputUnderruns() == 0, "repeat double-counted");
        }
        for (int route=0; route<2; route++) {
            d = new ReceiverDiagnostics();
            int track = route == 0 ? 3 : 0, usb = route == 1 ? 3 : 0;
            d.sample(0,track,usb,0,0);
            check(d.audioTrackUnderruns==track && d.usbUnderruns==usb &&
                    d.bufferStarvations==0 && d.outputUnderruns()==3, "output only");
            check(!d.waitingForData() && d.lastRecoveryMs==-1, "output does not start recovery");
            d.sample(1,track*2,usb*2,5,420);
            check(d.bufferStarvations==1 && d.outputUnderruns()==6, "concurrent sources");
            check(!d.sample(1,track*2,usb*2,5,420), "repeat simultaneous reading");
        }
        d.rememberUsb(7);
        check(d.sample(1,0,0,5,420) && d.usbUnderruns==7, "final USB sample before close");
        d.sample(2,1,0,5,420);
        check(d.outputUnderruns()==8 && d.bufferStarvations==2, "USB to AudioTrack handover");
        d.empty(0L,1);
        d.data(60_000_000_000L,2);
        check(!d.waitingForData() && d.lastRecoveryMs==-1, "pause/flush invalidates timing");
        d.empty(61_000_000_000L,2);
        d.data(61_070_000_000L,2);
        check(d.lastRecoveryMs==70, "new recovery after pause");
        d = new ReceiverDiagnostics();
        check(d.outputUnderruns()==0 && d.bufferStarvations==0 && d.lastRecoveryMs==-1,
                "no carry between tracks");
    }
}
