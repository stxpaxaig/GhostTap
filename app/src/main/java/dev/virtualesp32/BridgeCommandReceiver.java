package dev.virtualesp32;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.net.Uri;
import org.json.JSONObject;
import java.io.File;

/** Handles Ghost Tap IPC commands directly from explicit broadcasts. */
public class BridgeCommandReceiver extends BroadcastReceiver {
    private static boolean busListenerRegistered = false;

    /** Registers the bus listener that re-broadcasts guest events (UART_RX, GPIO_CHANGED,
     * ERROR) to Ghost Tap. Idempotent: registering twice is harmless. Called once at app
     * start from MainActivity.onCreate (D5) so Ghost Tap gets UART events for UI-started
     * guests too, and kept on the receiver START/RESET paths so a process woken by
     * broadcast alone still registers it. Public so MainActivity can call it. */
    public static synchronized void ensureBusListener(final Context context) {
        if (busListenerRegistered) return;
        busListenerRegistered = true;
        BridgeEventBus.addListener(new BridgeEventBus.Listener() {
            @Override public void onGuestStarted() {}
            @Override public void onGuestStopped() {}
            @Override public void onGuestReset() {}
            @Override public void onUartRx(String data) {
                Intent i = new Intent("dev.virtualesp32.event.UART_RX");
                i.putExtra("data", data);
                i.setPackage("com.ghosttap");
                context.sendBroadcast(i);
            }
            @Override public void onGpioChanged(int pin, boolean high, boolean isOutput) {
                Intent i = new Intent("dev.virtualesp32.event.GPIO_CHANGED");
                i.putExtra("pin", pin);
                i.putExtra("high", high);
                i.putExtra("isOutput", isOutput);
                i.setPackage("com.ghosttap");
                context.sendBroadcast(i);
            }
            @Override public void onError(String message) {
                Intent i = new Intent("dev.virtualesp32.event.ERROR");
                i.putExtra("message", message);
                i.setPackage("com.ghosttap");
                context.sendBroadcast(i);
            }
        });
    }

    private void log(Context context, String msg) {
        try (java.io.FileWriter w = new java.io.FileWriter(
                new File(context.getFilesDir(), "bridge_receiver.log"), true)) {
            w.write(System.currentTimeMillis() + " " + msg + "\n");
        } catch (Exception ignored) {}
    }

    private void sendEvent(Context context, Intent event) {
        try {
            event.setPackage("com.ghosttap");
            context.sendBroadcast(event);
        } catch (Exception ignored) {}
    }

    private void sendError(Context context, String message) {
        Intent i = new Intent("dev.virtualesp32.event.ERROR");
        i.putExtra("message", message);
        sendEvent(context, i);
    }

    /** Ensure a real Classic ESP32 guest is ready for the requested operation.
     * The bundled, validated MicroPython image is the first-run default; a
     * user-imported image always takes precedence. */
    private boolean ensureFirmwareAvailable(Context context) throws Exception {
        VirtualHal hal = VirtualHal.get(context);
        String path = hal.get("firmwareImagePath", "");
        if (!path.isEmpty()) {
            File existing = new File(path);
            FirmwareImageManager.Inspection check = existing.isFile()
                    ? FirmwareImageManager.inspect(existing) : null;
            if (check != null && check.valid) return true;
        }
        FirmwareImageManager.Inspection imported =
                FirmwareImageManager.importBuiltinAndInspect(context);
        if (!imported.valid || imported.image == null) {
            sendError(context, "Bundled Classic ESP32 firmware could not be prepared: " + imported.summary);
            return false;
        }
        hal.put("firmwareImagePath", imported.image.getAbsolutePath());
        hal.put("firmwareImageSummary", imported.summary);
        hal.log("EMU", imported.summary + "; default firmware prepared automatically");
        Intent loaded = new Intent("dev.virtualesp32.event.FIRMWARE_LOADED");
        loaded.putExtra("fileName", "virtualesp32-test-micropython-4mb.bin");
        loaded.putExtra("filePath", imported.image.getAbsolutePath());
        loaded.putExtra("fileSize", imported.image.length());
        loaded.putExtra("imageType", "Bundled Classic ESP32 MicroPython merged flash image");
        loaded.putExtra("validationSummary", imported.summary);
        loaded.putExtra("isBuiltin", true);
        sendEvent(context, loaded);
        return true;
    }

    private boolean ensureGuestRunning(Context context) throws Exception {
        if (FirmwareEmulatorRuntime.running()) return true;
        if (!ensureFirmwareAvailable(context)) return false;
        ensureBusListener(context.getApplicationContext());
        VirtualHal hal = VirtualHal.get(context);
        String path = hal.get("firmwareImagePath", "");
        String result = FirmwareEmulatorRuntime.start(context, new File(path));
        long deadline = System.currentTimeMillis() + 8_000L;
        while ("starting".equals(result) && System.currentTimeMillis() < deadline) {
            Thread.sleep(100L);
            result = FirmwareEmulatorRuntime.status();
        }
        if (!"running".equals(result) || !FirmwareEmulatorRuntime.running()) {
            sendError(context, "Classic ESP32/QEMU did not reach running state (" +
                    FirmwareEmulatorRuntime.status() + "; " + result + ")");
            return false;
        }
        sendEvent(context, new Intent("dev.virtualesp32.event.GUEST_STARTED"));
        return true;
    }

    @Override public void onReceive(Context context, Intent intent) {
        handleCommand(context, intent);
    }

    /** Runs inside ClassicEsp32RuntimeService's isolated :classic process. */
    void handleCommand(Context context, Intent intent) {
        log(context, "RECEIVER FIRED");
        if (intent == null || intent.getAction() == null) {
            log(context, "NULL INTENT/ACTION");
            return;
        }
        final String action = intent.getAction();
        log(context, "ACTION=" + action);
        try {
            switch (action) {
                case "dev.virtualesp32.action.LOAD_FIRMWARE": {
                    Uri selectedUri = intent.getData();
                    if (selectedUri == null) {
                        String uriExtra = intent.getStringExtra("uri");
                        if (uriExtra != null && !uriExtra.trim().isEmpty()) {
                            selectedUri = Uri.parse(uriExtra);
                        }
                    }
                    // Backward compatibility with older controllers that sent a file path.
                    if (selectedUri == null) {
                        String legacyPath = intent.getStringExtra("path");
                        if (legacyPath != null && !legacyPath.trim().isEmpty()) {
                            selectedUri = Uri.fromFile(new File(legacyPath));
                        }
                    }
                    if (selectedUri == null) {
                        sendError(context, "LOAD_FIRMWARE failed: no content URI or legacy path supplied");
                        log(context, "LOAD_FIRMWARE FAILED: missing URI/path");
                        break;
                    }
                    FirmwareImageManager.Inspection imported =
                            FirmwareImageManager.importAndInspect(context, selectedUri);
                    if (!imported.valid || imported.image == null) {
                        sendError(context, "LOAD_FIRMWARE rejected: " + imported.summary);
                        log(context, "LOAD_FIRMWARE REJECTED: " + imported.summary);
                        break;
                    }
                    VirtualHal hal = VirtualHal.get(context);
                    hal.put("firmwareImagePath", imported.image.getAbsolutePath());
                    hal.put("firmwareImageSummary", imported.summary);
                    hal.log("EMU", imported.summary + "; imported only, not executed");

                    Intent loaded = new Intent("dev.virtualesp32.event.FIRMWARE_LOADED");
                    // Extra names match VirtualEsp32Client (Ghost Tap) exactly:
                    // fileName / filePath / fileSize / isBuiltin (B-1). The old
                    // names (path / filename / size) made Ghost Tap fall back to
                    // "firmware.bin", 0 KB, isBuiltin=false. isBuiltin is false
                    // here because this file was picked by the user — a real
                    // value the receiver knows, not a default.
                    loaded.putExtra("fileName", imported.image.getName());
                    loaded.putExtra("filePath", imported.image.getAbsolutePath());
                    loaded.putExtra("fileSize", imported.image.length());
                    loaded.putExtra("imageType", "ESP-IDF merged ESP32 flash image");
                    loaded.putExtra("validationSummary", imported.summary);
                    loaded.putExtra("isBuiltin", false);
                    loaded.putExtra("summary", imported.summary);
                    sendEvent(context, loaded);
                    log(context, "LOAD_FIRMWARE OK: " + imported.image.length() + " bytes");
                    break;
                }
                case "dev.virtualesp32.action.EJECT_FIRMWARE": {
                    // B-2: re-added (removed in the repaired build, D8). Clears
                    // the imported firmware: stops a running guest first so
                    // QEMU releases the flash file, deletes flash-image.bin,
                    // clears the stored path/summary, then reports
                    // FIRMWARE_EJECTED so Ghost Tap clears its firmware display.
                    // Ejecting when nothing is loaded is a success — the state
                    // is already empty.
                    ensureBusListener(context.getApplicationContext());
                    FirmwareEmulatorRuntime.stop();
                    boolean removed = FirmwareImageManager.ejectImportedImage(context);
                    if (!removed) {
                        sendError(context, "EJECT_FIRMWARE failed: the loaded software file could not be removed");
                        log(context, "EJECT FAILED: flash-image.bin could not be deleted");
                        break;
                    }
                    VirtualHal hal = VirtualHal.get(context);
                    hal.put("firmwareImagePath", "");
                    hal.put("firmwareImageSummary", "");
                    hal.log("EMU", "Imported firmware removed");
                    sendEvent(context, new Intent("dev.virtualesp32.event.FIRMWARE_EJECTED"));
                    log(context, "EJECT OK");
                    break;
                }
                case "dev.virtualesp32.action.USE_BUILTIN_FIRMWARE": {
                    FirmwareImageManager.Inspection imported =
                            FirmwareImageManager.importBuiltinAndInspect(context);
                    if (!imported.valid || imported.image == null) {
                        sendError(context, "USE_BUILTIN_FIRMWARE rejected: " + imported.summary);
                        log(context, "USE_BUILTIN REJECTED: " + imported.summary);
                        break;
                    }
                    VirtualHal hal = VirtualHal.get(context);
                    hal.put("firmwareImagePath", imported.image.getAbsolutePath());
                    hal.put("firmwareImageSummary", imported.summary);
                    hal.log("EMU", imported.summary + "; bundled MicroPython firmware imported, not yet executed");
                    Intent loaded = new Intent("dev.virtualesp32.event.FIRMWARE_LOADED");
                    loaded.putExtra("fileName", "virtualesp32-test-micropython-4mb.bin");
                    loaded.putExtra("filePath", imported.image.getAbsolutePath());
                    loaded.putExtra("fileSize", imported.image.length());
                    loaded.putExtra("imageType", "Bundled Classic ESP32 MicroPython merged flash image");
                    loaded.putExtra("validationSummary", imported.summary);
                    loaded.putExtra("isBuiltin", true);
                    loaded.putExtra("summary", imported.summary);
                    sendEvent(context, loaded);
                    log(context, "USE_BUILTIN OK: " + imported.image.length() + " bytes");
                    break;
                }
                case "dev.virtualesp32.action.START_GUEST": {
                    if (ensureGuestRunning(context)) {
                        log(context, "START OK: embedded QEMU runtime confirmed running");
                    } else {
                        log(context, "START FAILED: embedded QEMU runtime did not start");
                    }
                    break;
                }
                case "dev.virtualesp32.action.STOP_GUEST": {
                    FirmwareEmulatorRuntime.stop();
                    sendEvent(context, new Intent("dev.virtualesp32.event.GUEST_STOPPED"));
                    log(context, "STOP OK");
                    break;
                }
                // RESET_GUEST is a FULL restart (D4): stop() tears the session down, then
                // start() builds a new one (flash re-inspected, UART re-created, GPIO
                // monitor restarted). That is NOT the same as FirmwareEmulatorRuntime.reset()
                // (soft reset, same session) used by the app UI and the bridge service.
                // The firmware path is checked BEFORE stop() so a restart that cannot
                // proceed never tears down a running guest. GUEST_RESET is sent only when
                // the restart actually reaches running.
                case "dev.virtualesp32.action.RESET_GUEST": {
                    try {
                        if (!ensureFirmwareAvailable(context)) break;
                        FirmwareEmulatorRuntime.stop();
                        if (ensureGuestRunning(context)) {
                            sendEvent(context, new Intent("dev.virtualesp32.event.GUEST_RESET"));
                            log(context, "RESET OK: embedded runtime confirmed running");
                        }
                    } catch (Exception e) {
                        sendError(context, "RESET failed: " + e.getMessage());
                        log(context, "RESET FAILED: " + e);
                    }
                    break;
                }
                case "dev.virtualesp32.action.SEND_UART": {
                    String data = intent.getStringExtra("data");
                    if (data == null) data = "";
                    if (!ensureGuestRunning(context) || !FirmwareEmulatorRuntime.writeUart(data + "\n")) {
                        sendError(context, "SEND_UART failed: embedded guest UART is not connected");
                        log(context, "SEND_UART FAILED: embedded guest not connected");
                    } else {
                        log(context, "SEND_UART OK: " + data);
                    }
                    break;
                }
                case "dev.virtualesp32.action.WRITE_GPIO": {
                    int pin = intent.getIntExtra("pin", -1);
                    boolean high = intent.getBooleanExtra("high", false);
                    if (!ensureGuestRunning(context)) {
                        log(context, "WRITE_GPIO FAILED: embedded guest could not start");
                    } else if (pin == 4) {
                        try {
                            ClassicEsp32QemuBackend.nativeSetGpio4(high ? 1 : 0);
                            Intent event = new Intent("dev.virtualesp32.event.GPIO_CHANGED");
                            event.putExtra("pin", 4);
                            event.putExtra("high", high);
                            event.putExtra("isOutput", false);
                            sendEvent(context, event);
                        } catch (Throwable t) {
                            sendError(context, "WRITE_GPIO pin 4 failed: " + t.getMessage());
                        }
                    } else {
                        sendError(context, "WRITE_GPIO failed: GPIO " + pin + " is not supported by this bridge");
                    }
                    log(context, "WRITE_GPIO pin=" + pin + " high=" + high);
                    break;
                }
                case "dev.virtualesp32.action.QUERY_STATUS": {
                    JSONObject j = new JSONObject();
                    // D3: status() reconciles the Java flag with the native QEMU session state,
                    // so this reports RUNNING only while QEMU is actually alive — never RUNNING
                    // after QEMU has exited. "starting" is reported while QEMU is still coming
                    // up; "error" when the session died under a "running" flag.
                    String reconciled = FirmwareEmulatorRuntime.status();
                    j.put("status", "running".equals(reconciled) ? "RUNNING" : "starting".equals(reconciled) ? "STARTING" : "error".equals(reconciled) ? "ERROR" : "STOPPED");
                    j.put("cpu", "Xtensa LX6 / Classic ESP32");
                    j.put("backend", "Native QEMU");
                    j.put("firmware", FirmwareEmulatorRuntime.running() ? "running" : "starting".equals(reconciled) ? "starting" : "not loaded");
                    Intent event = new Intent("dev.virtualesp32.event.STATUS");
                    event.putExtra("data", j.toString());
                    sendEvent(context, event);
                    log(context, "QUERY_STATUS sent");
                    break;
                }
                case "dev.virtualesp32.action.READ_GPIO": {
                    int pin = intent.getIntExtra("pin", -1);
                    if (!ensureGuestRunning(context)) {
                        log(context, "READ_GPIO FAILED: embedded guest could not start");
                    } else if (pin == 2) {
                        int value;
                        try { value = ClassicEsp32QemuBackend.nativeGetGpio2(); }
                        catch (Throwable t) {
                            sendError(context, "READ_GPIO pin 2 failed: " + t.getMessage());
                            break;
                        }
                        Intent event = new Intent("dev.virtualesp32.event.GPIO_VALUE");
                        event.putExtra("pin", 2);
                        event.putExtra("value", value);
                        sendEvent(context, event);
                    } else {
                        sendError(context, "READ_GPIO failed: GPIO " + pin + " is not supported by this bridge");
                    }
                    log(context, "READ_GPIO pin=" + pin);
                    break;
                }
                case C6SimulationService.ACTION_START:
                case C6SimulationService.ACTION_RUN:
                case C6SimulationService.ACTION_QUERY:
                case C6SimulationService.ACTION_STOP: {
                    Intent service = new Intent(context, C6SimulationService.class).setAction(action);
                    if (intent.hasExtra("seconds")) service.putExtra("seconds", intent.getDoubleExtra("seconds", 10.0));
                    if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(service);
                    else context.startService(service);
                    log(context, "C6 simulation command forwarded: " + action);
                    break;
                }
                default:
                    sendError(context, "Unsupported bridge command: " + action);
                    log(context, "UNSUPPORTED ACTION=" + action);
            }
        } catch (Exception e) {
            log(context, "HANDLER EXCEPTION: " + e);
            sendError(context, "Command failed: " + e.getMessage());
        }
    }
}
