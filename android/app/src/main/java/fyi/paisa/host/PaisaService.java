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
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;

public class PaisaService extends Service {
    public static final String ACTION_START = "fyi.paisa.host.START";
    public static final String ACTION_STOP = "fyi.paisa.host.STOP";
    public static final String EXTRA_CONFIG_PATH = "config_path";
    private static final String CHANNEL_ID = "paisa_host_server";
    private static final int NOTIFICATION_ID = 7301;
    private static final String PREFS = "paisa_host";
    private static final String TAG = "PaisaHost";

    private volatile Process serverProcess;
    private volatile boolean stopping;

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_START : intent.getAction();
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
        startServer(configPath);
        return START_STICKY;
    }

    private void startServer(String configPath) {
        if (serverProcess != null && serverProcess.isAlive()) return;
        if (configPath == null) {
            setState(false, "Choose a data folder first.");
            stopSelf();
            return;
        }

        File server = new File(getApplicationInfo().nativeLibraryDir, "libpaisa.so");
        File ledger = new File(getApplicationInfo().nativeLibraryDir, "libledger.so");
        if (!server.canExecute() || !ledger.canExecute()) {
            setState(false, "The bundled Android runtime is missing. Reinstall the APK.");
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
            return;
        }

        try {
            stopping = false;
            setState(false, "Starting Paisa…");
            ProcessBuilder builder = new ProcessBuilder(server.getAbsolutePath(), "serve", "--host", "0.0.0.0", "--port", "7500", "--config", configPath);
            builder.redirectErrorStream(true);
            builder.environment().put("PAISA_DB_PATH", new File(getFilesDir(), "paisa.db").getAbsolutePath());
            builder.environment().put("PAISA_LEDGER_PATH", ledger.getAbsolutePath());
            builder.environment().put("LD_LIBRARY_PATH", getApplicationInfo().nativeLibraryDir);
            serverProcess = builder.start();
            Process process = serverProcess;

            new Thread(() -> monitor(process), "paisa-server-monitor").start();
            new Thread(() -> waitForReady(process), "paisa-server-ready").start();
        } catch (Exception error) {
            Log.e(TAG, "Could not start Paisa", error);
            setState(false, error.getMessage() == null ? "Could not start Paisa." : error.getMessage());
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
        }
    }

    private void monitor(Process process) {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
            String line;
            while ((line = reader.readLine()) != null) Log.i(TAG, line);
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
            if (!stopping) setState(false, "Paisa stopped (exit " + exitCode + ").");
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
        }
    }

    private void waitForReady(Process process) {
        for (int attempt = 0; attempt < 40 && process.isAlive(); attempt++) {
            if (isReady()) {
                if (serverProcess == process) setState(true, "");
                return;
            }
            try { Thread.sleep(500); } catch (InterruptedException error) { Thread.currentThread().interrupt(); return; }
        }
        if (process.isAlive() && serverProcess == process) {
            setState(false, "Paisa did not become ready. Check the folder and Ledger journal.");
        }
    }

    private boolean isReady() {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL("http://127.0.0.1:7500/api/ping").openConnection();
            connection.setConnectTimeout(300);
            connection.setReadTimeout(300);
            return connection.getResponseCode() == 200;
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
        setState(false, "");
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    private void setState(boolean running, String error) {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putBoolean("server_running", running)
                .putString("server_error", error == null ? "" : error)
                .apply();
        if (running) {
            NotificationManager manager = getSystemService(NotificationManager.class);
            manager.notify(NOTIFICATION_ID, buildNotification("Running on port 7500"));
        }
    }

    private void startForegroundCompat() {
        Notification notification = buildNotification("Starting Paisa server…");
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
