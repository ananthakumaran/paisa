package fyi.paisa.host;

import android.app.Activity;
import android.Manifest;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.pm.PackageManager;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.net.Inet4Address;
import java.net.NetworkInterface;
import java.util.Collections;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MainActivity extends Activity {
    private static final int REQUEST_ALL_FILES = 4101;
    private static final int REQUEST_FOLDER = 4102;
    private static final int REQUEST_NOTIFICATIONS = 4103;
    private static final String PREFS = "paisa_host";
    private static final String PREF_FOLDER = "data_folder";
    private TextView folderText;
    private TextView statusText;
    private TextView addressText;
    private Button chooseButton;
    private Button startButton;
    private Button stopButton;
    private Button openButton;
    private Button diagnosticsButton;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable refreshStatus = new Runnable() {
        @Override public void run() {
            render();
            handler.postDelayed(this, 750);
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);

        ScrollView scroll = new ScrollView(this);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(24), dp(30), dp(24), dp(24));
        scroll.addView(page);

        TextView title = new TextView(this);
        title.setText("Paisa Host");
        title.setTextSize(28);
        title.setGravity(Gravity.CENTER_VERTICAL);
        page.addView(title, matchWrap());

        TextView intro = new TextView(this);
        intro.setText("Run Paisa from your synced folder. The server keeps running while this app is in the background.");
        intro.setTextSize(16);
        intro.setPadding(0, dp(10), 0, dp(22));
        page.addView(intro, matchWrap());

        chooseButton = button("Choose Syncthing folder");
        chooseButton.setOnClickListener(view -> chooseFolder());
        page.addView(chooseButton, matchWrap());

        folderText = label();
        folderText.setPadding(0, dp(10), 0, dp(14));
        page.addView(folderText, matchWrap());

        statusText = label();
        statusText.setTextSize(18);
        statusText.setPadding(0, dp(10), 0, dp(8));
        page.addView(statusText, matchWrap());

        diagnosticsButton = button("View startup diagnostics");
        diagnosticsButton.setOnClickListener(view -> showDiagnostics());
        page.addView(diagnosticsButton, matchWrap());

        addressText = label();
        addressText.setPadding(0, 0, 0, dp(16));
        page.addView(addressText, matchWrap());

        startButton = button("Start Paisa server");
        startButton.setOnClickListener(view -> startServer());
        page.addView(startButton, matchWrap());

        stopButton = button("Stop Paisa server");
        stopButton.setOnClickListener(view -> stopServer());
        page.addView(stopButton, matchWrap());

        openButton = button("Open Paisa");
        openButton.setOnClickListener(view -> openPaisa());
        page.addView(openButton, matchWrap());

        setContentView(scroll);
        render();
    }

    @Override
    protected void onResume() {
        super.onResume();
        render();
        handler.post(refreshStatus);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(refreshStatus);
        super.onPause();
    }

    private void chooseFolder() {
        if (Build.VERSION.SDK_INT >= 30 && !Environment.isExternalStorageManager()) {
            Intent permission = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            startActivityForResult(permission, REQUEST_ALL_FILES);
            return;
        }
        openFolderPicker();
    }

    private void openFolderPicker() {
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        picker.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION |
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(picker, REQUEST_FOLDER);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_ALL_FILES) {
            if (Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager()) {
                openFolderPicker();
            } else {
                showMessage("Paisa needs shared-folder access so Syncthing and the server use the same files.");
            }
            return;
        }
        if (requestCode != REQUEST_FOLDER || resultCode != RESULT_OK || data == null || data.getData() == null) {
            return;
        }

        Uri uri = data.getData();
        try {
            int flags = data.getFlags() & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            getContentResolver().takePersistableUriPermission(uri, flags);
            File folder = resolveSharedFolder(uri);
            if (!new File(folder, "paisa.yaml").exists() && !new File(folder, "main.ledger").exists()) {
                confirmCreateJournal(folder);
                return;
            }
            prepareFolder(folder);
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(PREF_FOLDER, folder.getAbsolutePath()).apply();
            render();
            showMessage("Paisa folder selected.");
        } catch (Exception error) {
            showMessage("Could not use that folder: " + error.getMessage());
        }
    }

    private File resolveSharedFolder(Uri uri) throws Exception {
        if (!"com.android.externalstorage.documents".equals(uri.getAuthority()) || !DocumentsContract.isTreeUri(uri)) {
            throw new IllegalArgumentException("Choose a regular folder in shared storage, such as Documents/Paisa.");
        }
        String documentId = DocumentsContract.getTreeDocumentId(uri);
        int colon = documentId.indexOf(':');
        if (colon < 1) throw new IllegalArgumentException("The selected folder has no local filesystem path.");
        String volume = documentId.substring(0, colon);
        String relative = documentId.substring(colon + 1);
        File root = "primary".equalsIgnoreCase(volume)
                ? Environment.getExternalStorageDirectory()
                : new File("/storage", volume);
        File folder = new File(root, relative).getCanonicalFile();
        if (!folder.isDirectory()) throw new IllegalArgumentException("The selected folder is unavailable.");
        return folder;
    }

    private void prepareFolder(File folder) throws Exception {
        File config = new File(folder, "paisa.yaml");
        if (!config.exists()) {
            java.nio.file.Files.write(config.toPath(), "journal_path: main.ledger\ndb_path: paisa.db\ndefault_currency: INR\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }

        String yaml = new String(java.nio.file.Files.readAllBytes(config.toPath()), java.nio.charset.StandardCharsets.UTF_8);
        Matcher matcher = Pattern.compile("(?m)^\\s*journal_path\\s*:\\s*([^#\\r\\n]+)").matcher(yaml);
        if (!matcher.find()) throw new IllegalArgumentException("paisa.yaml has no journal_path setting.");
        String journalPath = matcher.group(1).trim().replaceAll("^[\\\"']|[\\\"']$", "");
        File configuredJournal = new File(journalPath);
        if (!configuredJournal.isAbsolute()) configuredJournal = new File(folder, journalPath);
        if (!configuredJournal.isFile()) throw new IllegalArgumentException("The journal in paisa.yaml could not be found: " + journalPath);
    }

    private void confirmCreateJournal(File folder) {
        new android.app.AlertDialog.Builder(this)
                .setTitle("Create a new journal?")
                .setMessage("This folder is empty. Create paisa.yaml and main.ledger here?")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Create", (dialog, which) -> {
                    try {
                        java.nio.file.Files.write(new File(folder, "main.ledger").toPath(), new byte[0]);
                        java.nio.file.Files.write(new File(folder, "paisa.yaml").toPath(), "journal_path: main.ledger\ndb_path: paisa.db\ndefault_currency: INR\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
                        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(PREF_FOLDER, folder.getAbsolutePath()).apply();
                        render();
                    } catch (Exception error) {
                        showMessage("Could not create the journal: " + error.getMessage());
                    }
                })
                .show();
    }

    private void startServer() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQUEST_NOTIFICATIONS);
            return;
        }
        String folder = getSharedPreferences(PREFS, MODE_PRIVATE).getString(PREF_FOLDER, null);
        if (folder == null) {
            chooseFolder();
            return;
        }
        Intent intent = new Intent(this, PaisaService.class).setAction(PaisaService.ACTION_START);
        intent.putExtra(PaisaService.EXTRA_CONFIG_PATH, new File(folder, "paisa.yaml").getAbsolutePath());
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent); else startService(intent);
        render();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_NOTIFICATIONS) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                startServer();
            } else {
                showMessage("Allow notifications so Android can show the server's running status.");
            }
        }
    }

    private void stopServer() {
        startService(new Intent(this, PaisaService.class).setAction(PaisaService.ACTION_STOP));
        render();
    }

    private void openPaisa() {
        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("http://127.0.0.1:7500")));
    }

    private void render() {
        if (folderText == null) return;
        String folder = getSharedPreferences(PREFS, MODE_PRIVATE).getString(PREF_FOLDER, null);
        boolean running = getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("server_running", false);
        boolean starting = getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("server_starting", false);
        String error = getSharedPreferences(PREFS, MODE_PRIVATE).getString("server_error", "");
        String serverLog = getSharedPreferences(PREFS, MODE_PRIVATE).getString("server_log", "");
        folderText.setText(folder == null ? "No data folder selected" : "Data folder\n" + folder);
        statusText.setText(!error.isEmpty() ? "Server error\n" + error : (running ? "Server is running" : (starting ? "Starting Paisa server…" : "Server is stopped")));
        addressText.setText(running ? "On this device: http://127.0.0.1:7500\nOn this network: " + lanAddress() : "");
        startButton.setEnabled(!running && !starting);
        stopButton.setEnabled(running || starting);
        openButton.setEnabled(running);
        chooseButton.setEnabled(!running);
        diagnosticsButton.setVisibility(serverLog.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void showDiagnostics() {
        String diagnostics = getSharedPreferences(PREFS, MODE_PRIVATE).getString("server_log", "No server output has been captured yet.");
        TextView content = new TextView(this);
        content.setText(diagnostics.isEmpty() ? "No server output has been captured yet." : diagnostics);
        content.setTextIsSelectable(true);
        content.setTextSize(13);
        content.setPadding(dp(18), dp(12), dp(18), dp(12));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        new android.app.AlertDialog.Builder(this)
                .setTitle("Server diagnostics")
                .setView(scroll)
                .setNegativeButton("Close", null)
                .setPositiveButton("Copy", (dialog, which) -> {
                    ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    clipboard.setPrimaryClip(ClipData.newPlainText("Paisa Host diagnostics", diagnostics));
                    showMessage("Diagnostics copied. Review them before sharing; they can include local file paths.");
                })
                .show();
    }

    private String lanAddress() {
        try {
            for (NetworkInterface network : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                for (java.net.InetAddress address : Collections.list(network.getInetAddresses())) {
                    if (address instanceof Inet4Address && !address.isLoopbackAddress() && !address.isLinkLocalAddress()) {
                        return "http://" + address.getHostAddress() + ":7500";
                    }
                }
            }
        } catch (Exception ignored) { }
        return "Connect the phone to Wi-Fi to show its network address.";
    }

    private TextView label() {
        TextView view = new TextView(this);
        view.setTextSize(15);
        return view;
    }

    private Button button(String text) {
        Button button = new Button(this);
        button.setText(text);
        return button;
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void showMessage(String message) {
        new android.app.AlertDialog.Builder(this).setMessage(message).setPositiveButton("OK", null).show();
    }
}
