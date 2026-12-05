package dev.virtualesp32;

import android.app.*;
import android.content.*;
import android.os.Build;
import android.os.IBinder;
import org.json.JSONObject;

/** Foreground owner for the ESP32-C6 shared-medium simulation. */
public final class C6SimulationService extends Service {
    public static final String ACTION_START = "dev.virtualesp32.action.C6_START";
    public static final String ACTION_RUN = "dev.virtualesp32.action.C6_RUN";
    public static final String ACTION_QUERY = "dev.virtualesp32.action.C6_QUERY";
    public static final String ACTION_STOP = "dev.virtualesp32.action.C6_STOP";
    public static final String EVENT_STATUS = "dev.virtualesp32.event.C6_STATUS";
    private static final String CHANNEL = "c6_simulation";
    private final Object lock = new Object();
    private C6SimulationRuntime runtime;
    private Thread worker;
    private volatile boolean stopping;

    @Override public void onCreate() { super.onCreate(); createChannel(); }
    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_QUERY : intent.getAction();
        if (ACTION_STOP.equals(action)) {
            stopping = true;
            synchronized (lock) { if (runtime != null) { runtime.close(); runtime = null; } }
            publish("STOPPED", "Simulation stopped");
            stopForeground(true); stopSelf(); return START_NOT_STICKY;
        }
        startForeground(18, notification("ESP32-C6 simulation ready"));
        if (ACTION_START.equals(action)) startDemo();
        else if (ACTION_RUN.equals(action)) {
            double seconds = intent.getDoubleExtra("seconds", 10.0);
            runTo(Math.max(0.0, Math.min(600.0, seconds)) * 1_000_000_000.0);
        } else if (ACTION_QUERY.equals(action)) {
            boolean hasRuntime;
            synchronized (lock) { hasRuntime = runtime != null; }
            if (hasRuntime) publishStats("READY");
            else {
                publish("STOPPED", "No ESP32-C6 simulation session is active");
                stopForeground(true);
                stopSelf(startId);
                return START_NOT_STICKY;
            }
        }
        return START_STICKY;
    }

    private void startDemo() {
        synchronized (lock) { if (runtime != null) { publishStats("READY"); return; } }
        if (worker != null && worker.isAlive()) return;
        stopping = false;
        worker = new Thread(() -> {
            C6SimulationRuntime created = null;
            try {
                created = new C6SimulationRuntime();
                created.loadEnergyDetectionDemo(getApplicationContext());
                created.selectChannel26();
                String scannerBoot = new String(created.takeConsole(2), java.nio.charset.StandardCharsets.UTF_8);
                if (!scannerBoot.contains("libbtbb version")) {
                    throw new IllegalStateException("Energy-scanner firmware boot marker was not observed; refusing to report READY");
                }
                synchronized (lock) {
                    if (stopping) { created.close(); return; }
                    runtime = created;
                    created = null;
                }
                publishStats("READY");
            } catch (Throwable t) {
                if (created != null) created.close();
                publish("ERROR", "ESP32-C6 startup failed: " + t.getMessage());
            }
        }, "ghosttap-c6-setup");
        worker.start();
    }

    private void runTo(double targetNs) {
        if (worker != null && worker.isAlive()) return;
        worker = new Thread(() -> {
            try {
                C6SimulationRuntime r;
                synchronized (lock) { r = runtime; }
                if (r == null) { publish("ERROR", "Start the C6 simulation before running it"); return; }
                while (!stopping) {
                    double now;
                    synchronized (lock) {
                        if (runtime != r) return;
                        now = r.stat(0, 3);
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
                    j.put("simulatedSeconds", r.stat(0, 3) / 1e9);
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
            .setSmallIcon(android.R.drawable.stat_sys_upload_done).build();
    }
    @Override public void onDestroy() {
        stopping = true;
        synchronized (lock) { if (runtime != null) { runtime.close(); runtime = null; } }
        super.onDestroy();
    }
}
