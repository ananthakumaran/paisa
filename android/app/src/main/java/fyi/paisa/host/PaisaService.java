package fyi.paisa.host;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;

public class PaisaService extends Service {
    public static final String ACTION_START = "fyi.paisa.host.START";
    public static final String ACTION_STOP = "fyi.paisa.host.STOP";
    public static final String ACTION_RESTART = "fyi.paisa.host.RESTART";
    public static final String ACTION_CLEAR_LOGS = "fyi.paisa.host.CLEAR_LOGS";
    public static final String EXTRA_CONFIG_PATH = "config_path";
    private static final String CHANNEL_ID = "paisa_host_server";
    private static final int NOTIFICATION_ID = 7301;
    private static final String PREFS = "paisa_host";
    private static final String PREF_PORT = "server_port";
    private static final String PREF_ACTIVE_PORT = "active_server_port";
    private static final String TAG = "PaisaHost";
    private static final int MAX_DIAGNOSTIC_CHARS = 8000;

    private volatile Process serverProcess;
    private volatile boolean stopping;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Object diagnosticLock = new Object();
    private final StringBuilder diagnosticLog = new StringBuilder();

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_START : intent.getAction();
        if (ACTION_CLEAR_LOGS.equals(action)) {
            resetDiagnostics();
            Process process = serverProcess;
            boolean serviceActive = (process != null && process.isAlive())
                    || getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("server_starting", false);
            if (!serviceActive) {
                stopSelf();
                return START_NOT_STICKY;
            }
            return START_STICKY;
        }
        if (ACTION_STOP.equals(action)) {
            stopServer();
            return START_NOT_STICKY;
        }

        String configPath = intent == null ? null : intent.getStringExtra(EXTRA_CONFIG_PATH);
        if (configPath == null) {
            String folder = getSharedPreferences(PREFS, MODE_PRIVATE).getString("data_folder", null);
            if (folder != null) configPath = new File(folder, "paisa.yaml").getAbsolutePath();
        }
        startForegroundCompat();
        if (ACTION_RESTART.equals(action)) restartServer(configPath);
        else startServer(configPath);
        return START_STICKY;
    }

    private void restartServer(String configPath) {
        Process previous = serverProcess;
        if (previous == null || !previous.isAlive()) {
            startServer(configPath);
            return;
        }
        stopping = true;
        serverProcess = null;
        setState(false, true, "");
        new Thread(() -> {
            previous.destroy();
            try {
                if (!previous.waitFor(3, java.util.concurrent.TimeUnit.SECONDS)) previous.destroyForcibly();
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                previous.destroyForcibly();
            }
            mainHandler.post(() -> {
                stopping = false;
                startServer(configPath);
            });
        }, "paisa-server-restart").start();
    }

    private void startServer(String configPath) {
        if (serverProcess != null && serverProcess.isAlive()) return;
        int port = getSharedPreferences(PREFS, MODE_PRIVATE).getInt(PREF_PORT, 7500);
        resetDiagnostics();
        appendDiagnostic("Paisa Host startup");
        appendDiagnostic("Android SDK: " + Build.VERSION.SDK_INT);
        if (configPath == null) {
            appendDiagnostic("No config path was provided. Select the Syncthing folder again.");
            setState(false, false, "Choose a data folder first.");
            stopSelf();
            return;
        }

        File server = new File(getApplicationInfo().nativeLibraryDir, "libpaisa.so");
        File ledger = new File(getApplicationInfo().nativeLibraryDir, "libledger_cli.so");
        appendDiagnostic("Config: " + configPath);
        appendDiagnostic("Server executable: " + server.getAbsolutePath());
        appendDiagnostic("Ledger executable: " + ledger.getAbsolutePath());
        File config = new File(configPath);
        File folder = config.getParentFile();
        appendDiagnostic("Config exists/readable: " + config.isFile() + "/" + config.canRead());
        appendDiagnostic("Data folder exists/readable/writable: " + (folder != null && folder.isDirectory()) + "/" + (folder != null && folder.canRead()) + "/" + (folder != null && folder.canWrite()));
        if (!config.isFile() || !config.canRead()) {
            appendDiagnostic("The selected config file is missing or unreadable.");
            setState(false, false, "Cannot read paisa.yaml. Re-select the data folder and check its permissions.");
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
            return;
        }
        try (FileInputStream ignored = new FileInputStream(config)) {
            appendDiagnostic("Config file can be opened.");
        } catch (Exception error) {
            appendDiagnostic("Opening config failed: " + Log.getStackTraceString(error));
            setState(false, false, "Cannot read paisa.yaml. See startup diagnostics.");
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
            return;
        }
        if (!server.canExecute() || !ledger.canExecute()) {
            appendDiagnostic("Bundled executable check failed (server executable=" + server.canExecute() + ", Ledger executable=" + ledger.canExecute() + ").");
            setState(false, false, "The bundled Android runtime is missing. Reinstall the APK.");
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
            return;
        }

        try {
            stopping = false;
            setState(false, true, "");
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putInt("active_server_port", port).apply();
            appendDiagnostic("Starting Go server process.");
            ProcessBuilder builder = new ProcessBuilder(server.getAbsolutePath(), "serve", "--host", "0.0.0.0", "--port", Integer.toString(port), "--config", configPath);
            builder.redirectErrorStream(true);
            builder.environment().put("PAISA_DB_PATH", new File(getFilesDir(), "paisa.db").getAbsolutePath());
            builder.environment().put("PAISA_LEDGER_PATH", ledger.getAbsolutePath());
            builder.environment().put("LD_LIBRARY_PATH", getApplicationInfo().nativeLibraryDir);
            appendDiagnostic("Starting Go server process with Ledger mode and private database at " + builder.environment().get("PAISA_DB_PATH") + ".");
            serverProcess = builder.start();
            Process process = serverProcess;

            new Thread(() -> monitor(process), "paisa-server-monitor").start();
            new Thread(() -> waitForReady(process, port), "paisa-server-ready").start();
        } catch (Exception error) {
            Log.e(TAG, "Could not start Paisa", error);
            appendDiagnostic("Could not start server process:\n" + Log.getStackTraceString(error));
            setState(false, false, error.getMessage() == null ? "Could not start Paisa." : error.getMessage());
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
        }
    }

    private void monitor(Process process) {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
            String line;
            while ((line = reader.readLine()) != null) {
                Log.i(TAG, line);
                appendDiagnostic(line);
            }
        } catch (Exception error) {
            Log.w(TAG, "Server output closed", error);
        }

        int exitCode;
        try {
            exitCode = process.waitFor();
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            return;
        }

        if (serverProcess == process) {
            serverProcess = null;
            appendDiagnostic("Server process exited with code " + exitCode + ".");
            if (!stopping) setState(false, false, "Paisa stopped (exit " + exitCode + "). See startup diagnostics for details.");
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
        }
    }

    private void waitForReady(Process process, int port) {
        for (int attempt = 0; attempt < 240 && process.isAlive(); attempt++) {
            if (isReady(port)) {
                appendDiagnostic("Paisa host status is available after approximately " + (attempt / 2) + " seconds.");
                if (serverProcess == process) {
                    setState(true, false, "");
                }
                return;
            }
            if (attempt > 0 && attempt % 20 == 0) {
                appendDiagnostic("Still waiting for host status on port " + port + " after " + (attempt / 2) + " seconds; server process is alive.");
            }
            try { Thread.sleep(500); } catch (InterruptedException error) { Thread.currentThread().interrupt(); return; }
        }
        if (process.isAlive() && serverProcess == process) {
            appendDiagnostic("Timed out after 120 seconds waiting for host status on port " + port + ".");
            appendDiagnostic("The server may still have been loading the journal; stop and retry after checking these details.");
            serverProcess = null;
            process.destroy();
            setState(false, false, "No response from Paisa after 120 seconds. See startup diagnostics.");
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
        }
    }

    private boolean isReady(int port) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL("http://127.0.0.1:" + port + "/host/status").openConnection();
            connection.setConnectTimeout(300);
            connection.setReadTimeout(300);
            int responseCode = connection.getResponseCode();
            return responseCode == HttpURLConnection.HTTP_OK;
        } catch (Exception ignored) {
            return false;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private void stopServer() {
        stopping = true;
        Process process = serverProcess;
        serverProcess = null;
        if (process != null) {
            process.destroy();
            new Thread(() -> {
                try {
                    if (!process.waitFor(3, java.util.concurrent.TimeUnit.SECONDS)) process.destroyForcibly();
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    process.destroyForcibly();
                }
            }, "paisa-server-stop").start();
        }
        setState(false, false, "");
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    private void setState(boolean running, boolean starting, String error) {
        android.content.SharedPreferences.Editor editor = getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putBoolean("server_running", running)
                .putBoolean("server_starting", starting)
                .putString("server_error", error == null ? "" : error);
        if (running) {
            int activePort = getSharedPreferences(PREFS, MODE_PRIVATE).getInt(PREF_ACTIVE_PORT, -1);
            editor.putInt(PREF_ACTIVE_PORT, activePort > 0 ? activePort : getSharedPreferences(PREFS, MODE_PRIVATE).getInt(PREF_PORT, 7500));
        } else {
            editor.putInt(PREF_ACTIVE_PORT, -1);
        }
        editor.apply();
        if (running) {
            NotificationManager manager = getSystemService(NotificationManager.class);
            manager.notify(NOTIFICATION_ID, buildNotification("Running on port " + getSharedPreferences(PREFS, MODE_PRIVATE).getInt(PREF_ACTIVE_PORT, 7500)));
        }
    }

    private void resetDiagnostics() {
        synchronized (diagnosticLock) {
            diagnosticLog.setLength(0);
        }
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString("server_log", "").apply();
    }

    private void appendDiagnostic(String line) {
        line = line.replaceAll("\\x1B\\[[0-?]*[ -/]*[@-~]", "")
                .replaceAll("\\s+clientIP=.*$", "");
        String output;
        synchronized (diagnosticLock) {
            diagnosticLog.append(line).append('\n');
            if (diagnosticLog.length() > MAX_DIAGNOSTIC_CHARS) {
                int removeThrough = diagnosticLog.length() - MAX_DIAGNOSTIC_CHARS;
                int nextLine = diagnosticLog.indexOf("\n", removeThrough);
                diagnosticLog.delete(0, nextLine >= 0 ? nextLine + 1 : removeThrough);
            }
            output = diagnosticLog.toString();
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString("server_log", output).apply();
        }
    }

    private void startForegroundCompat() {
        Notification notification = buildNotification("Starting on port " + getSharedPreferences(PREFS, MODE_PRIVATE).getInt(PREF_PORT, 7500));
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    private Notification buildNotification(String message) {
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent openPending = PendingIntent.getActivity(this, 1, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent stop = new Intent(this, PaisaService.class).setAction(ACTION_STOP);
        PendingIntent stopPending = PendingIntent.getService(this, 2, stop, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        return builder.setSmallIcon(android.R.drawable.ic_menu_view)
                .setContentTitle("Paisa Host")
                .setContentText(message)
                .setContentIntent(openPending)
                .setOngoing(true)
                .addAction(android.R.drawable.ic_media_pause, "Stop", stopPending)
                .build();
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID, "Paisa server", NotificationManager.IMPORTANCE_LOW);
            getSystemService(NotificationManager.class).createNotificationChannel(channel);
        }
    }

    @Override
    public void onDestroy() {
        stopping = true;
        Process process = serverProcess;
        serverProcess = null;
        if (process != null) process.destroy();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
