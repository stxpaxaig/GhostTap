package dev.virtualesp32;

import android.content.Context;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Native ESP32-C6 shared-medium simulator bridge.
 *
 * This runtime is additive: it does not replace the Classic ESP32 QEMU guest.
 * All methods are serialized by the owning service; callers must not invoke
 * them concurrently on the same handle.
 */
public final class C6SimulationRuntime implements AutoCloseable {
    static {
        try {
            System.loadLibrary("esp32sim_wasm");
            System.loadLibrary("ghosttap_c6_jni");
        } catch (Throwable error) {
            throw new ExceptionInInitializerError(
                "C6 native runtime load failed; process64=" + android.os.Process.is64Bit() +
                "; supportedAbis=" + java.util.Arrays.toString(android.os.Build.SUPPORTED_ABIS) +
                "; cause=" + error.getClass().getName() + ": " + error.getMessage());
        }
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
    public double nowNs() { ensureOpen(); return nativeNowNs(handle); }
    public void setGpioInput(int node, int pin, boolean high) {
        ensureOpen();
        check(nativeGpioSetInput(handle, node, pin, high), "GPIO input");
    }

    /**
     * Load the exact three-node C6 energy-detection fixture used by ESP32sim CI:
     * two Contiki-NG broadcasters and the actual Waveshare C6 energy scanner.
     * Images are bundled by the Android CI build from the pinned ESP32sim source.
     */
    public void loadEnergyDetectionDemo(Context context) throws IOException {
        ensureOpen();
        byte[] rom = readAsset(context, "c6-sim/esp32c6_rev0_rom.elf");
        byte[] txBoot = readAsset(context, "c6-sim/c6-contiki-bootloader.bin");
        byte[] txPtable = readAsset(context, "c6-sim/c6-contiki-ptable.bin");
        byte[] txApp = readAsset(context, "c6-sim/c6-contiki.bin");
        byte[] scanBoot = readAsset(context, "c6-sim/c6-energy-bootloader.bin");
        byte[] scanPtable = readAsset(context, "c6-sim/c6-energy-ptable.bin");
        byte[] scanApp = readAsset(context, "c6-sim/c6-energy_scan.bin");

        int n0 = addNode(new byte[]{2,0,0,0,0,1}, 4, 0, 0, 0, "waveshare-c6-lcd147");
        int n1 = addNode(new byte[]{2,0,0,0,0,2}, 4, 26_337_000_000.0, 2, 0, "waveshare-c6-lcd147");
        int n2 = addNode(new byte[]{2,0,0,0,0,3}, 4, 0, 1, 1, "waveshare-c6-lcd147");
        if (n0 != 0 || n1 != 1 || n2 != 2) throw new IOException("Could not create all three ESP32-C6 nodes");
        for (int node : new int[]{n0, n1}) {
            loadChecked(node, 0, rom); loadChecked(node, 1, txBoot);
            loadChecked(node, 2, txPtable); loadChecked(node, 3, txApp);
        }
        loadChecked(n2, 0, rom); loadChecked(n2, 1, scanBoot);
        loadChecked(n2, 2, scanPtable); loadChecked(n2, 3, scanApp);
        boot();
    }

    /** The scanner's BOOT button is GPIO9; sixteen low/high presses select channel 26. */
    public void selectChannel26() {
        ensureOpen();
        double[][] pressesMs = {
            {1000,1100},{2500,2600},{4000,4100},{5500,5600},
            {7000,7100},{8500,8600},{10000,10100},{11500,11600},
            {13000,13100},{14500,14600},{16000,16100},{17500,17600},
            {19000,19100},{20500,20600},{22000,22100},{23500,23600}
        };
        for (double[] pulse : pressesMs) {
            runUntil(pulse[0] * 1_000_000.0);
            setGpioInput(2, 9, false);
            runUntil(pulse[1] * 1_000_000.0);
            setGpioInput(2, 9, true);
        }
    }

    /** Run the same ten-minute simulated observation window used by the passing CI fixture. */
    public void runEnergyDetectionAcceptanceWindow() {
        ensureOpen();
        runUntil(600_000_000_000.0);
    }

    private void loadChecked(int node, int kind, byte[] image) throws IOException {
        int rc = load(node, kind, image);
        if (rc != 0) throw new IOException("ESP32-C6 node " + node + " image kind " + kind + " rejected (" + rc + ")");
    }
    private static byte[] readAsset(Context context, String path) throws IOException {
        try (InputStream in = context.getAssets().open(path);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[16384]; int n;
            while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
            return out.toByteArray();
        }
    }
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
    private static native double nativeNowNs(long handle);
    private static native int nativeGpioSetInput(long handle, int node, int pin, boolean high);
    private static native double nativeStat(long handle, int node, int which);
    private static native byte[] nativeTakeConsole(long handle, int node);
}
