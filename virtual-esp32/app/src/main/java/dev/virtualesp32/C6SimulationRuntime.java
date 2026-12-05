package dev.virtualesp32;

/**
 * Native ESP32-C6 shared-medium simulator bridge.
 *
 * This runtime is additive: it does not replace the Classic ESP32 QEMU guest.
 * All methods are serialized by the owning service; callers must not invoke
 * them concurrently on the same handle.
 */
public final class C6SimulationRuntime implements AutoCloseable {
    static {
        System.loadLibrary("esp32sim_wasm");
        System.loadLibrary("ghosttap_c6_jni");
    }

    private long handle;
    public C6SimulationRuntime() {
        handle = nativeCreate(100_000.0);
        if (handle == 0) throw new IllegalStateException("ESP32-C6 simulation runtime could not be created");
    }

    public int addNode(byte[] mac, int flashMb, double startNs, double x, double y, String board) {
        ensureOpen();
        return nativeAddNode(handle, mac, flashMb, startNs, x, y, board);
    }
    /** LoadKind values: ROM=0, bootloader=1, partitions=2, app=3, symbols=4, flash=5. */
    public int load(int node, int kind, byte[] image) {
        ensureOpen();
        return nativeLoad(handle, node, kind, image);
    }
    public void boot() { ensureOpen(); check(nativeBoot(handle), "boot"); }
    public void runUntil(double untilNs) { ensureOpen(); nativeRun(handle, untilNs); }
    /** Stats: tx=0, rx=1, dropped=2, node time ns=3, halted=6, ED scans=7,
     * peak ED dBm=8, packet-correlated ED scans=9, packet peak dBm=10,
     * RF injections=27, channel-26 injections=43, channel-26 TX=59,
     * overlap ticks=64. */
    public double stat(int node, int metric) { ensureOpen(); return nativeStat(handle, node, metric); }
    public byte[] takeConsole(int node) { ensureOpen(); return nativeTakeConsole(handle, node); }

    private void ensureOpen() {
        if (handle == 0) throw new IllegalStateException("ESP32-C6 simulation runtime is closed");
    }
    private static void check(int result, String operation) {
        if (result != 0) throw new IllegalStateException("ESP32-C6 " + operation + " failed (" + result + ")");
    }
    @Override public synchronized void close() {
        if (handle != 0) { nativeDelete(handle); handle = 0; }
    }

    private static native long nativeCreate(double sliceNs);
    private static native void nativeDelete(long handle);
    private static native int nativeAddNode(long handle, byte[] mac, int flashMb,
            double startNs, double x, double y, String board);
    private static native int nativeLoad(long handle, int node, int kind, byte[] bytes);
    private static native int nativeBoot(long handle);
    private static native void nativeRun(long handle, double untilNs);
    private static native double nativeStat(long handle, int node, int which);
    private static native byte[] nativeTakeConsole(long handle, int node);
}
