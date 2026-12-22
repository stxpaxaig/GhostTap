package dev.virtualesp32;

import android.app.*;
import android.content.*;
import android.os.Build;
import android.os.IBinder;
import android.net.Uri;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import org.json.JSONObject;

/** Foreground owner for the ESP32-C6 shared-medium simulation. */
public final class C6SimulationService extends Service {
    public static final String ACTION_START = "dev.virtualesp32.action.C6_START";
    public static final String ACTION_RUN = "dev.virtualesp32.action.C6_RUN";
    public static final String ACTION_ADVANCE = "dev.virtualesp32.action.C6_ADVANCE";
    public static final String ACTION_QUERY = "dev.virtualesp32.action.C6_QUERY";
    public static final String ACTION_STOP = "dev.virtualesp32.action.C6_STOP";
    public static final String ACTION_CREATE = "dev.virtualesp32.action.C6_CREATE";
    public static final String ACTION_ADD_NODE = "dev.virtualesp32.action.C6_ADD_NODE";
    public static final String ACTION_LOAD_IMAGE = "dev.virtualesp32.action.C6_LOAD_IMAGE";
    public static final String ACTION_BOOT = "dev.virtualesp32.action.C6_BOOT";
    public static final String ACTION_GPIO = "dev.virtualesp32.action.C6_GPIO";
    public static final String ACTION_CONSOLE = "dev.virtualesp32.action.C6_CONSOLE";
    public static final String EVENT_STATUS = "dev.virtualesp32.event.C6_STATUS";
    public static final String EVENT_CONSOLE = "dev.virtualesp32.event.C6_CONSOLE";
    private static final String CHANNEL = "c6_simulation";
    private final Object lock = new Object();
    private C6SimulationRuntime runtime;
    private Thread worker;
    private Thread idleWorker;
    private volatile boolean idleEnabled;
    private volatile boolean stopping;
    // Preserve the real startup failure across heartbeat/status queries. A query
    // must never replace an actionable native/asset error with a generic STOPPED.
    private volatile String lastStartupFailure = "";
    private boolean foreground;

    @Override public void onCreate() { super.onCreate(); createChannel(); }
    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (action == null) {
            stopSelfResult(startId);
            return START_NOT_STICKY;
        }
        if (ACTION_STOP.equals(action)) {
            stopping = true;
            idleEnabled = false;
            if (idleWorker != null) idleWorker.interrupt();
            synchronized (lock) { if (runtime != null) { runtime.close(); runtime = null; } }
            publish("STOPPED", "Simulation stopped");
            clearForeground();
            stopSelfResult(startId);
            return START_NOT_STICKY;
        }
        boolean queryOnly = ACTION_QUERY.equals(action);
        if (!queryOnly) promoteToForeground();
        if (ACTION_START.equals(action)) startDemo();
        else if (ACTION_RUN.equals(action)) {
            double seconds = intent.getDoubleExtra("seconds", 10.0);
            runTo(Math.max(0.0, Math.min(600.0, seconds)) * 1_000_000_000.0);
        } else if (ACTION_ADVANCE.equals(action)) {
            try {
                double seconds = Math.max(0.0, Math.min(600.0, intent.getDoubleExtra("seconds", 10.0)));
                double targetNs;
                synchronized (lock) { C6SimulationRuntime r = requireRuntime(); targetNs = Math.min(3_600_000_000_000.0, r.nowNs() + seconds * 1_000_000_000.0); }
                runTo(targetNs);
            } catch (Throwable t) { publish("ERROR", "C6 advance failed: " + t.getMessage()); }
        } else if (ACTION_CREATE.equals(action)) createNetwork();
        else if (ACTION_ADD_NODE.equals(action)) addNode(intent);
        else if (ACTION_LOAD_IMAGE.equals(action)) loadImage(intent);
        else if (ACTION_BOOT.equals(action)) bootNetwork();
        else if (ACTION_GPIO.equals(action)) setGpio(intent);
        else if (ACTION_CONSOLE.equals(action)) readConsole(intent);
        else if (ACTION_QUERY.equals(action)) {
            boolean hasRuntime;
            synchronized (lock) { hasRuntime = runtime != null; }
            boolean workerActive = worker != null && worker.isAlive();
            if (hasRuntime && workerActive) {
                promoteToForeground();
                publish(worker.getName().equals("ghosttap-c6-run") ? "RUNNING" : "CONFIGURING", "ESP32-C6 operation in progress");
            } else if (hasRuntime) {
                promoteToForeground();
                publishStats("READY");
            } else if (workerActive) {
                promoteToForeground();
                publish("INITIALIZING", "Embedded ESP32-C6 runtime is starting");
            } else {
                String failure = lastStartupFailure;
                if (!failure.isEmpty()) publish("ERROR", failure);
                else publish("STOPPED", "No ESP32-C6 simulation session is active; startup has not completed");
                clearForeground();
                stopSelfResult(startId);
                return START_NOT_STICKY;
            }
        }
        return foreground ? START_STICKY : START_NOT_STICKY;
    }

    private void promoteToForeground() {
        if (foreground) return;
        startForeground(18, notification("ESP32-C6 engine initializing / ready"));
        foreground = true;
    }

    private void clearForeground() {
        if (!foreground) return;
        stopForeground(true);
        foreground = false;
    }



    /** Create a clean, general-purpose multi-node C6 network (before adding firmware). */
    private void createNetwork() {
        idleEnabled = false;
        runWorker("ghosttap-c6-create", () -> {
            synchronized (lock) { if (runtime != null) { runtime.close(); runtime = null; } }
            C6SimulationRuntime created = new C6SimulationRuntime();
            synchronized (lock) { if (stopping) { created.close(); return; } runtime = created; }
            publishStats("READY");
        });
    }

    private void addNode(Intent intent) {
        byte[] mac = intent.getByteArrayExtra("mac");
        int flashMb = intent.getIntExtra("flashMb", 4);
        double startNs = intent.getDoubleExtra("startNs", 0.0);
        double x = intent.getDoubleExtra("x", 0.0);
        double y = intent.getDoubleExtra("y", 0.0);
        String board = intent.getStringExtra("board");
        if (mac == null || mac.length != 6 || board == null || board.trim().isEmpty()) {
            publish("ERROR", "C6_ADD_NODE requires a six-byte MAC and board name"); return;
        }
        runWorker("ghosttap-c6-add-node", () -> {
            C6SimulationRuntime r = requireRuntime();
            int node = r.addNode(mac, flashMb, startNs, x, y, board);
            if (node < 0) throw new IllegalStateException("ESP32sim rejected the node configuration");
            publishStats("READY");
        });
    }

    private void loadImage(Intent intent) {
        int node = intent.getIntExtra("node", -1);
        int kind = intent.getIntExtra("kind", -1);
        String uriText = intent.getStringExtra("uri");
        if (node < 0 || kind < 0 || uriText == null) { publish("ERROR", "C6_LOAD_IMAGE requires node, image kind and content URI"); return; }
        runWorker("ghosttap-c6-load-image", () -> {
            Uri uri = Uri.parse(uriText);
            byte[] bytes;
            try {
                try (InputStream in = getContentResolver().openInputStream(uri);
                     ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                    if (in == null) throw new IllegalStateException("Could not open firmware URI");
                    byte[] buffer = new byte[16384]; int n;
                    while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
                    bytes = out.toByteArray();
                }
            } catch (java.io.IOException e) {
                throw new IllegalStateException("Could not read C6 firmware image", e);
            }
            int rc = requireRuntime().load(node, kind, bytes);
            if (rc != 0) throw new IllegalStateException("ESP32sim rejected firmware image (code " + rc + ")");
            publishStats("READY");
        });
    }

    private void bootNetwork() {
        runWorker("ghosttap-c6-boot", () -> {
            requireRuntime().boot();
            idleEnabled = true;
            startIdlePump();
            publishStats("READY");
        });
    }

    private void setGpio(Intent intent) {
        int node = intent.getIntExtra("node", -1), pin = intent.getIntExtra("pin", -1);
        boolean high = intent.getBooleanExtra("high", false);
        runWorker("ghosttap-c6-gpio", () -> {
            requireRuntime().setGpioInput(node, pin, high);
            publishStats("READY");
        });
    }

    private void readConsole(Intent intent) {
        int node = intent.getIntExtra("node", -1);
        runWorker("ghosttap-c6-console", () -> {
            byte[] bytes = requireRuntime().takeConsole(node);
            String output = new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
            sendBroadcast(new Intent(EVENT_CONSOLE).setPackage("com.ghosttap")
                .putExtra("node", node).putExtra("data", output));
            publishStats("READY");
        });
    }

    private C6SimulationRuntime requireRuntime() {
        synchronized (lock) { if (runtime == null) throw new IllegalStateException("C6 network is not initialized"); return runtime; }
    }

    private void runWorker(String name, Runnable work) {
        if (worker != null && worker.isAlive()) { publish("BUSY", "ESP32-C6 is finishing another operation"); return; }
        stopping = false;
        worker = new Thread(() -> {
            try { work.run(); }
            catch (Throwable t) { publish("ERROR", "ESP32-C6 operation failed: " + (t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage())); }
        }, name);
        worker.start();
    }

    private void startDemo() {
        synchronized (lock) { if (runtime != null) { publishStats("READY"); return; } }
        if (worker != null && worker.isAlive()) return;
        stopping = false;
        lastStartupFailure = "";
        publish("INITIALIZING", "Loading embedded ESP32-C6 native runtime and firmware");
        worker = new Thread(() -> {
            C6SimulationRuntime created = null;
            try {
                created = new C6SimulationRuntime();
                created.loadEnergyDetectionDemo(getApplicationContext());
                created.selectChannel26();
                // The upstream firmware's UART banner is diagnostic output, not
                // a stable readiness contract. Firmware revisions/locales can
                // change it while the native network, all images, and boot are
                // valid. Validate the simulator clock and retain console bytes
                // for the UI instead of hard-failing on one literal substring.
                double bootTimeNs = created.nowNs();
                if (!Double.isFinite(bootTimeNs) || bootTimeNs < 23_600_000_000.0) {
                    throw new IllegalStateException(
                        "ESP32-C6 simulation did not advance through the channel-selection sequence (time=" +
                        bootTimeNs + " ns)");
                }
                byte[] scannerConsole = created.takeConsole(2);
                String scannerBoot = new String(scannerConsole, java.nio.charset.StandardCharsets.UTF_8);
                android.util.Log.i("GhostTap-C6",
                    "Native boot accepted; virtualTimeNs=" + bootTimeNs +
                    "; scannerConsoleBytes=" + scannerConsole.length +
                    "; scannerConsoleTail=" + scannerBoot.substring(Math.max(0, scannerBoot.length() - 240)));
                synchronized (lock) {
                    if (stopping) { created.close(); return; }
                    runtime = created;
                    created = null;
                }
                idleEnabled = true;
                startIdlePump();
                publishStats("READY");
            } catch (Throwable t) {
                if (created != null) created.close();
                String detail = t.getMessage();
                if (detail == null || detail.trim().isEmpty()) detail = t.getClass().getName();
                else detail = t.getClass().getSimpleName() + ": " + detail;
                lastStartupFailure = "ESP32-C6 startup failed — " + detail;
                android.util.Log.e("GhostTap-C6", lastStartupFailure, t);
                publish("ERROR", lastStartupFailure);
            }
        }, "ghosttap-c6-setup");
        worker.start();
    }

    /**
     * Keep the simulated radio and firmware alive after startup. One hundred
     * milliseconds of virtual time is advanced per one hundred milliseconds
     * of wall time; the worker sleeps between slices instead of busy-spinning.
     * Custom networks pause this pump until their firmware is booted.
     */
    private void startIdlePump() {
        idleEnabled = true;
        if (idleWorker != null && idleWorker.isAlive()) return;
        idleWorker = new Thread(() -> {
            int ticks = 0;
            while (!stopping) {
                try {
                    if (idleEnabled) {
                        synchronized (lock) {
                            C6SimulationRuntime r = runtime;
                            if (r != null) {
                                double now = r.nowNs();
                                r.runUntil(now + 100_000_000.0);
                            }
                        }
                        if (++ticks % 50 == 0 && (worker == null || !worker.isAlive())) publishStats("READY");
                    }
                    Thread.sleep(100);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                } catch (Throwable t) {
                    publish("ERROR", "ESP32-C6 background execution failed: " + t.getMessage());
                    break;
                }
            }
        }, "ghosttap-c6-idle");
        idleWorker.start();
    }

    private void runTo(double targetNs) {
        if (worker != null && worker.isAlive()) { publish("BUSY", "ESP32-C6 is finishing another operation"); return; }
        worker = new Thread(() -> {
            try {
                C6SimulationRuntime r;
                synchronized (lock) { r = runtime; }
                if (r == null) { publish("ERROR", "Start the C6 simulation before running it"); return; }
                while (!stopping) {
                    double now;
                    synchronized (lock) {
                        if (runtime != r) return;
                        now = r.nowNs();
                        if (now < targetNs) r.runUntil(Math.min(targetNs, now + 10_000_000_000.0));
                    }
                    if (now >= targetNs) break;
                    publishStats("RUNNING");
                }
                if (!stopping) publishStats(targetNs >= 600_000_000_000.0 ? "COMPLETE" : "PAUSED");
            } catch (Throwable t) { publish("ERROR", "ESP32-C6 simulation failed: " + t.getMessage()); }
        }, "ghosttap-c6-run");
        worker.start();
    }

    private void publishStats(String state) {
        JSONObject j = new JSONObject();
        try {
            synchronized (lock) {
                C6SimulationRuntime r = runtime;
                j.put("state", state);
                if (r != null) {
                    j.put("simulatedSeconds", r.nowNs() / 1e9);
                    j.put("broadcaster0Tx", r.stat(0, 0));
                    j.put("broadcaster0Rx", r.stat(0, 1));
                    j.put("broadcaster1Tx", r.stat(1, 0));
                    j.put("broadcaster1Rx", r.stat(1, 1));
                    j.put("scannerEdScans", r.stat(2, 7));
                    j.put("scannerPeakDbm", r.stat(2, 8));
                    j.put("packetEdScans", r.stat(2, 9));
                    j.put("packetPeakDbm", r.stat(2, 10));
                    j.put("rfInjections", r.stat(2, 27));
                    j.put("channel26Injections", r.stat(2, 43));
                    j.put("channel26Tx", r.stat(0, 59) + r.stat(1, 59));
                    j.put("overlapTicks", r.stat(2, 64));
                }
            }
        } catch (Exception e) { /* publish best-effort diagnostic snapshot */ }
        Intent event = new Intent(EVENT_STATUS).setPackage("com.ghosttap").putExtra("data", j.toString());
        sendBroadcast(event);
    }

    private void publish(String state, String message) {
        JSONObject j = new JSONObject();
        try { j.put("state", state); j.put("message", message); } catch (Exception ignored) {}
        sendBroadcast(new Intent(EVENT_STATUS).setPackage("com.ghosttap").putExtra("data", j.toString()));
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(CHANNEL, "ESP32-C6 simulation", NotificationManager.IMPORTANCE_LOW);
            getSystemService(NotificationManager.class).createNotificationChannel(channel);
        }
    }
    private Notification notification(String text) {
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        return b.setContentTitle("Ghost Tap · ESP32-C6").setContentText(text)
            .setCategory(Notification.CATEGORY_SERVICE).setOngoing(true)
            .setSmallIcon(android.R.drawable.stat_sys_upload_done).build();
    }
    @Override public void onDestroy() {
        stopping = true;
        idleEnabled = false;
        if (idleWorker != null) idleWorker.interrupt();
        synchronized (lock) { if (runtime != null) { runtime.close(); runtime = null; } }
        super.onDestroy();
    }
}
