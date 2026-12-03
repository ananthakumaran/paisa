package fyi.paisa.host;

import android.Manifest;
import android.app.Activity;
import android.graphics.Insets;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.File;
import java.net.HttpURLConnection;
import java.net.Inet4Address;
import java.net.NetworkInterface;
import java.net.URL;
import java.util.Collections;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MainActivity extends Activity {
    private static final int REQUEST_ALL_FILES = 4101;
    private static final int REQUEST_FOLDER = 4102;
    private static final int REQUEST_NOTIFICATIONS = 4103;
    private static final String PREFS = "paisa_host";
    private static final String PREF_FOLDER = "data_folder";
    private static final int DEFAULT_PORT = 7500;
    private static final int MIN_PORT = 1024;
    private static final int MAX_PORT = 65535;

    private Palette palette;
    private LinearLayout root;
    private FrameLayout pageContent;
    private String activePage = "Home";
    private String pendingAction = PaisaService.ACTION_START;
    private boolean statusBarInitialized;
    private boolean autoStartChecked;
    private long lastLanAddressRefresh;
    private String cachedLanAddress = "";

    private TextView statusText;
    private TextView statusDetailText;
    private TextView addressText;
    private TextView folderText;
    private TextView cpuValue;
    private TextView memoryValue;
    private TextView uptimeValue;
    private TextView logsText;
    private TextView statusDot;
    private EditText logsSearch;
    private EditText portInput;
    private HostStatusBar statusBar;
    private Button serverActionButton;
    private Button restartButton;
    private Button openButton;

    private final ScheduledExecutorService monitor = Executors.newSingleThreadScheduledExecutor();
    private ScheduledFuture<?> monitorTask;

    private static final class Palette {
        final int background;
        final int card;
        final int raised;
        final int border;
        final int text;
        final int muted;
        final int accent;
        final int green = Color.rgb(34, 211, 78);
        final int yellow = Color.rgb(244, 190, 54);
        final int purple = Color.rgb(190, 48, 235);
        final int red = Color.rgb(242, 70, 82);

        Palette(boolean dark) {
            background = dark ? Color.rgb(8, 9, 13) : Color.rgb(246, 245, 250);
            card = dark ? Color.rgb(21, 22, 29) : Color.WHITE;
            raised = dark ? Color.rgb(30, 31, 40) : Color.rgb(239, 238, 245);
            border = dark ? Color.rgb(53, 54, 66) : Color.rgb(221, 219, 230);
            text = dark ? Color.rgb(247, 246, 250) : Color.rgb(28, 26, 34);
            muted = dark ? Color.rgb(172, 171, 184) : Color.rgb(103, 100, 113);
            accent = dark ? Color.rgb(194, 47, 235) : Color.rgb(151, 25, 202);
        }
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        applyPalette();
        buildShell();
        renderPage();
        if (!autoStartChecked) {
            autoStartChecked = true;
            android.content.SharedPreferences prefs = preferences();
            if (prefs.getBoolean("auto_start", false)
                    && prefs.getString(PREF_FOLDER, null) != null
                    && !prefs.getBoolean("server_running", false)
                    && !prefs.getBoolean("server_starting", false)) {
                performServerAction(PaisaService.ACTION_START);
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        lastLanAddressRefresh = 0;
        renderPage();
        startMonitoring();
    }

    @Override
    protected void onPause() {
        stopMonitoring();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        stopMonitoring();
        monitor.shutdownNow();
        super.onDestroy();
    }

    private void buildShell() {
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(palette.background);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            view.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        pageContent = new FrameLayout(this);
        root.addView(pageContent, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        root.addView(buildBottomNavigation(), matchWrap());
        setContentView(root);
        root.requestApplyInsets();
    }

    private LinearLayout buildBottomNavigation() {
        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setBaselineAligned(false);
        nav.setPadding(dp(10), dp(8), dp(10), dp(10));
        nav.setBackground(makeDrawable(palette.card, palette.border, 0, dp(1)));
        String[] names = {"Home", "Logs", "Settings"};
        String[] icons = {"⌂", "▤", "⚙"};
        for (int i = 0; i < names.length; i++) {
            final String name = names[i];
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.CENTER_VERTICAL);
            TextView icon = text(icons[i], 20, name.equals(activePage) ? palette.accent : palette.muted, true);
            TextView label = text(name, 11, name.equals(activePage) ? palette.accent : palette.muted, false);
            icon.setGravity(Gravity.CENTER);
            icon.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
            icon.setIncludeFontPadding(false);
            label.setGravity(Gravity.CENTER);
            label.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
            label.setIncludeFontPadding(false);
            item.addView(icon, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(25)));
            item.addView(label, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(18)));
            item.setPadding(0, dp(5), 0, dp(4));
            if (name.equals(activePage)) item.setBackground(makeDrawable(palette.raised, 0, dp(16)));
            item.setOnClickListener(view -> {
                activePage = name;
                renderPage();
            });
            nav.addView(item, new LinearLayout.LayoutParams(0, dp(54), 1));
        }
        return nav;
    }

    private void renderPage() {
        if (pageContent == null) return;
        pageContent.removeAllViews();
        statusBarInitialized = false;
        if (activePage.equals("Home")) {
            pageContent.addView(buildHomePage());
        } else if (activePage.equals("Logs")) {
            pageContent.addView(buildLogsPage());
        } else {
            pageContent.addView(buildSettingsPage());
        }
        if (root != null && root.getChildCount() > 1) {
            root.removeViewAt(1);
            root.addView(buildBottomNavigation(), matchWrap());
        }
        refreshHome(getCurrentSnapshot(false), false);
        if (activePage.equals("Logs")) refreshLogs();
    }

    private View buildHomePage() {
        LinearLayout page = page("Paisa Server", "Self-hosted personal finance server");

        LinearLayout statusCard = card(page);
        LinearLayout statusRow = row(statusCard);
        statusDot = text("●", 20, palette.green, true);
        statusRow.addView(statusDot, wrapWrap());
        addGap(statusRow, 10);
        statusText = text("Checking server…", 18, palette.text, true);
        statusRow.addView(statusText, new LinearLayout.LayoutParams(0, -2, 1));
        statusBar = new HostStatusBar(this);
        LinearLayout.LayoutParams barParams = matchWrap();
        barParams.topMargin = dp(18);
        statusCard.addView(statusBar, barParams);
        statusDetailText = text("", 13, palette.muted, false);
        statusDetailText.setPadding(0, dp(12), 0, 0);
        statusCard.addView(statusDetailText, matchWrap());

        LinearLayout addressCard = card(page);
        addressText = text("", 12, palette.muted, false);
        addressCard.addView(text("SERVER ADDRESS", 11, palette.muted, true));
        addressText.setPadding(0, dp(8), 0, dp(12));
        addressCard.addView(addressText, matchWrap());
        openButton = button("Open Web UI", true, view -> openPaisa());
        addressCard.addView(openButton, matchWrap());

        LinearLayout stats = row(page);
        cpuValue = addMetric(stats, "CPU");
        memoryValue = addMetric(stats, "Memory");
        uptimeValue = addMetric(stats, "Uptime");

        LinearLayout controls = row(page);
        controls.setPadding(0, dp(2), 0, 0);
        serverActionButton = button("Stop Server", true, view -> toggleServer());
        restartButton = button("Restart", false, view -> performServerAction(PaisaService.ACTION_RESTART));
        LinearLayout.LayoutParams controlParams = new LinearLayout.LayoutParams(0, dp(50), 1);
        controlParams.rightMargin = dp(8);
        controls.addView(serverActionButton, controlParams);
        LinearLayout.LayoutParams restartParams = new LinearLayout.LayoutParams(0, dp(50), 1);
        restartParams.leftMargin = dp(8);
        controls.addView(restartButton, restartParams);

        LinearLayout folderCard = card(page);
        folderCard.addView(text("DATA FOLDER", 11, palette.muted, true));
        folderText = text("", 13, palette.text, false);
        folderText.setPadding(0, dp(8), 0, dp(12));
        folderCard.addView(folderText, matchWrap());
        folderCard.addView(button("Choose Folder", false, view -> chooseFolder()), matchWrap());

        LinearLayout readyCard = card(page);
        readyCard.addView(text("HOST STATUS", 11, palette.muted, true));
        TextView help = text("The server keeps running in the background. Devices on this Wi-Fi network can open the LAN address above.", 13, palette.muted, false);
        help.setPadding(0, dp(8), 0, 0);
        readyCard.addView(help, matchWrap());
        return pageScroll(page);
    }

    private TextView addMetric(LinearLayout parent, String title) {
        LinearLayout metric = new LinearLayout(this);
        metric.setOrientation(LinearLayout.VERTICAL);
        metric.setPadding(dp(12), dp(14), dp(10), dp(14));
        metric.setBackground(makeDrawable(palette.card, palette.border, dp(17), dp(1)));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
        params.rightMargin = dp(5);
        params.leftMargin = dp(5);
        params.topMargin = dp(4);
        params.bottomMargin = dp(12);
        parent.addView(metric, params);
        metric.addView(text(title.toUpperCase(Locale.ROOT), 10, palette.muted, true));
        TextView value = text("—", 15, palette.text, true);
        value.setPadding(0, dp(7), 0, 0);
        metric.addView(value, matchWrap());
        return value;
    }

    private View buildLogsPage() {
        LinearLayout page = page("Logs", "Recent output from the Paisa server");
        logsSearch = new EditText(this);
        logsSearch.setSingleLine(true);
        logsSearch.setHint("Search logs…");
        logsSearch.setTextColor(palette.text);
        logsSearch.setHintTextColor(palette.muted);
        logsSearch.setTextSize(14);
        logsSearch.setPadding(dp(15), dp(8), dp(15), dp(8));
        logsSearch.setBackground(makeDrawable(palette.raised, palette.border, dp(14), dp(1)));
        LinearLayout.LayoutParams searchParams = matchWrap();
        searchParams.bottomMargin = dp(12);
        page.addView(logsSearch, searchParams);

        LinearLayout logCard = card(page);
        ScrollView logScroll = new ScrollView(this);
        logsText = text("", 11, palette.text, false);
        logsText.setTypeface(Typeface.MONOSPACE);
        logsText.setTextIsSelectable(true);
        logsText.setLineSpacing(dp(5), 1.0f);
        logScroll.addView(logsText, matchWrap());
        logCard.addView(logScroll, new LinearLayout.LayoutParams(-1, dp(430)));

        LinearLayout actions = row(page);
        actions.addView(button("Copy Logs", true, view -> copyLogs()), new LinearLayout.LayoutParams(0, dp(50), 1));
        LinearLayout.LayoutParams clearParams = new LinearLayout.LayoutParams(0, dp(50), 1);
        clearParams.leftMargin = dp(10);
        actions.addView(button("Clear", false, view -> clearLogs()), clearParams);

        logsSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { refreshLogs(); }
            @Override public void afterTextChanged(Editable s) { }
        });
        return pageScroll(page);
    }

    private View buildSettingsPage() {
        LinearLayout page = page("Settings", "Configure Paisa Host on this phone");

        LinearLayout appearance = card(page);
        appearance.addView(text("APPEARANCE", 11, palette.muted, true));
        LinearLayout themeOptions = row(appearance);
        themeOptions.setPadding(0, dp(10), 0, 0);
        String currentTheme = preferences().getString("theme", "system");
        addThemeOption(themeOptions, "System", "system", currentTheme);
        addThemeOption(themeOptions, "Light", "light", currentTheme);
        addThemeOption(themeOptions, "Dark", "dark", currentTheme);

        LinearLayout server = card(page);
        server.addView(text("PAISA SERVER", 11, palette.muted, true));
        Switch autoStart = new Switch(this);
        autoStart.setText("Auto-start on app launch");
        autoStart.setTextColor(palette.text);
        autoStart.setTextSize(14);
        autoStart.setChecked(preferences().getBoolean("auto_start", false));
        applySwitchStyle(autoStart);
        autoStart.setOnCheckedChangeListener((buttonView, checked) -> preferences().edit().putBoolean("auto_start", checked).apply());
        LinearLayout.LayoutParams switchParams = matchWrap();
        switchParams.topMargin = dp(8);
        server.addView(autoStart, switchParams);

        TextView portLabel = text("Server port", 13, palette.text, false);
        portLabel.setPadding(0, dp(16), 0, dp(6));
        server.addView(portLabel, matchWrap());
        LinearLayout portRow = row(server);
        portInput = new EditText(this);
        portInput.setSingleLine(true);
        portInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        portInput.setText(Integer.toString(currentPort()));
        portInput.setTextColor(palette.text);
        portInput.setTextSize(14);
        portInput.setPadding(dp(13), 0, dp(13), 0);
        portInput.setBackground(makeDrawable(palette.raised, palette.border, dp(13), dp(1)));
        portRow.addView(portInput, new LinearLayout.LayoutParams(0, dp(48), 1));
        LinearLayout.LayoutParams saveParams = new LinearLayout.LayoutParams(dp(94), dp(48));
        saveParams.leftMargin = dp(8);
        portRow.addView(button("Save", true, view -> savePort()), saveParams);
        TextView portHelp = text("Applies the next time the server starts.", 11, palette.muted, false);
        portHelp.setPadding(0, dp(6), 0, 0);
        server.addView(portHelp, matchWrap());

        LinearLayout folder = card(page);
        folder.addView(text("DATA FOLDER", 11, palette.muted, true));
        TextView folderPath = text("", 12, palette.text, false);
        folderPath.setPadding(0, dp(8), 0, dp(10));
        String path = preferences().getString(PREF_FOLDER, null);
        folderPath.setText(path == null ? "No folder selected" : path);
        folder.addView(folderPath, matchWrap());
        folder.addView(button("Choose Folder", false, view -> chooseFolder()), matchWrap());

        LinearLayout statusSettings = card(page);
        statusSettings.addView(text("STATUS GLOWBAR", 11, palette.muted, true));
        Switch showBar = new Switch(this);
        showBar.setText("Show status bar on Home");
        showBar.setTextColor(palette.text);
        showBar.setTextSize(14);
        showBar.setChecked(preferences().getBoolean("show_status_bar", true));
        applySwitchStyle(showBar);
        showBar.setOnCheckedChangeListener((buttonView, checked) -> {
            preferences().edit().putBoolean("show_status_bar", checked).apply();
            if (activePage.equals("Home")) renderPage();
        });
        LinearLayout.LayoutParams showBarParams = matchWrap();
        showBarParams.topMargin = dp(8);
        statusSettings.addView(showBar, showBarParams);
        TextView legend = text("Green · running    Purple · active or syncing\nYellow · stopped    Red · error", 12, palette.muted, false);
        legend.setPadding(0, dp(12), 0, 0);
        statusSettings.addView(legend, matchWrap());

        return pageScroll(page);
    }

    private void addThemeOption(LinearLayout parent, String label, String value, String selected) {
        boolean isSelected = value.equals(selected);
        TextView option = text(label, 12, isSelected ? palette.accent : palette.text, isSelected);
        option.setGravity(Gravity.CENTER);
        option.setBackground(makeDrawable(isSelected ? palette.raised : palette.card,
                isSelected ? palette.accent : palette.border, dp(12), dp(1)));
        option.setPadding(dp(4), dp(11), dp(4), dp(11));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
        params.rightMargin = dp(5);
        params.leftMargin = dp(5);
        params.topMargin = dp(10);
        parent.addView(option, params);
        option.setOnClickListener(view -> {
            preferences().edit().putString("theme", value).apply();
            applyPalette();
            renderPage();
        });
    }

    private void applySwitchStyle(Switch control) {
        int[][] states = {new int[]{android.R.attr.state_checked}, new int[0]};
        control.setThumbTintList(new ColorStateList(states, new int[]{palette.accent, palette.muted}));
        control.setTrackTintList(new ColorStateList(states, new int[]{blend(palette.accent, palette.background, 0.48f), palette.border}));
    }

    private int blend(int foreground, int background, float amount) {
        int red = Math.round(Color.red(foreground) * amount + Color.red(background) * (1 - amount));
        int green = Math.round(Color.green(foreground) * amount + Color.green(background) * (1 - amount));
        int blue = Math.round(Color.blue(foreground) * amount + Color.blue(background) * (1 - amount));
        return Color.rgb(red, green, blue);
    }

    private LinearLayout page(String title, String subtitle) {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(24), dp(20), dp(20));
        TextView heading = text(title, 25, palette.text, true);
        content.addView(heading, matchWrap());
        TextView sub = text(subtitle, 13, palette.muted, false);
        sub.setPadding(0, dp(4), 0, dp(18));
        content.addView(sub, matchWrap());
        return content;
    }

    private ScrollView pageScroll(View content) {
        if (content instanceof LinearLayout) {
            LinearLayout page = (LinearLayout) content;
            page.setPadding(page.getPaddingLeft(), page.getPaddingTop(), page.getPaddingRight(), page.getPaddingBottom() + dp(80));
        }
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.addView(content);
        return scroll;
    }

    private LinearLayout card(LinearLayout parent) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        card.setBackground(makeDrawable(palette.card, palette.border, dp(18), dp(1)));
        LinearLayout.LayoutParams params = matchWrap();
        params.bottomMargin = dp(12);
        parent.addView(card, params);
        return card;
    }

    private LinearLayout row(LinearLayout parent) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        parent.addView(row, matchWrap());
        return row;
    }

    private Button button(String label, boolean primary, View.OnClickListener listener) {
        Button button = new Button(this);
        button.setText(label);
        button.setTextSize(14);
        button.setAllCaps(false);
        button.setTextColor(primary ? Color.WHITE : palette.text);
        button.setMinHeight(dp(48));
        button.setPadding(dp(12), 0, dp(12), 0);
        button.setBackground(makeDrawable(primary ? palette.accent : palette.raised,
                primary ? palette.accent : palette.border, dp(14), dp(1)));
        button.setOnClickListener(listener);
        return button;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private void applyPalette() {
        String mode = preferences().getString("theme", "system");
        boolean systemDark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        boolean dark = mode.equals("dark") || (mode.equals("system") && systemDark);
        palette = new Palette(dark);
        if (root != null) root.setBackgroundColor(palette.background);
        Window window = getWindow();
        window.setStatusBarColor(palette.background);
        window.setNavigationBarColor(palette.background);
        int flags = dark ? 0 :
                (View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        window.getDecorView().setSystemUiVisibility(flags);
    }

    private GradientDrawable makeDrawable(int fill, int stroke, int radius, int strokeWidth) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(radius);
        if (strokeWidth > 0) drawable.setStroke(strokeWidth, stroke);
        return drawable;
    }

    private GradientDrawable makeDrawable(int fill, int stroke, int radius) {
        return makeDrawable(fill, stroke, radius, 0);
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams wrapWrap() {
        return new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    private void addGap(LinearLayout parent, int width) {
        View gap = new View(this);
        parent.addView(gap, new LinearLayout.LayoutParams(dp(width), 1));
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private android.content.SharedPreferences preferences() {
        return getSharedPreferences(PREFS, MODE_PRIVATE);
    }

    private void startMonitoring() {
        stopMonitoring();
        monitorTask = monitor.scheduleWithFixedDelay(() -> {
            HostSnapshot snapshot = getCurrentSnapshot(true);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                refreshHome(snapshot, true);
                if (activePage.equals("Logs")) refreshLogs();
            });
        }, 0, 2, TimeUnit.SECONDS);
    }

    private void stopMonitoring() {
        if (monitorTask != null) {
            monitorTask.cancel(false);
            monitorTask = null;
        }
    }

    private static final class HostSnapshot {
        boolean running;
        boolean starting;
        boolean busy;
        boolean syncing;
        String error;
        String cpu = "—";
        String memory = "—";
        String uptime = "—";
        int port;
    }

    private HostSnapshot getCurrentSnapshot(boolean queryServer) {
        android.content.SharedPreferences prefs = preferences();
        HostSnapshot snapshot = new HostSnapshot();
        snapshot.running = prefs.getBoolean("server_running", false);
        snapshot.starting = prefs.getBoolean("server_starting", false);
        snapshot.error = prefs.getString("server_error", "");
        snapshot.port = snapshot.running
                ? prefs.getInt("active_server_port", prefs.getInt("server_port", DEFAULT_PORT))
                : prefs.getInt("server_port", DEFAULT_PORT);
        if (queryServer && snapshot.running) queryServerStatus(snapshot);
        return snapshot;
    }

    private void queryServerStatus(HostSnapshot snapshot) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL("http://127.0.0.1:" + snapshot.port + "/host/status").openConnection();
            connection.setConnectTimeout(350);
            connection.setReadTimeout(350);
            connection.setUseCaches(false);
            if (connection.getResponseCode() != 200) return;
            BufferedReader reader = new BufferedReader(new InputStreamReader(connection.getInputStream(), java.nio.charset.StandardCharsets.UTF_8));
            String response = reader.readLine();
            if (response == null) return;
            JSONObject status = new JSONObject(response);
            snapshot.busy = status.optBoolean("busy", false);
            snapshot.syncing = status.optBoolean("syncing", false);
            double cpu = status.optDouble("cpu_percent", -1);
            long memory = status.optLong("memory_bytes", 0);
            long uptime = status.optLong("uptime_seconds", -1);
            if (cpu >= 0) snapshot.cpu = String.format(Locale.ROOT, "%.0f%%", cpu);
            if (memory > 0) snapshot.memory = formatMemory(memory);
            if (uptime >= 0) snapshot.uptime = formatDuration(uptime);
        } catch (Exception ignored) {
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private String formatMemory(long bytes) {
        if (bytes >= 1024L * 1024L * 1024L) return String.format(Locale.ROOT, "%.1f GB", bytes / (1024.0 * 1024.0 * 1024.0));
        return Math.round(bytes / (1024.0 * 1024.0)) + " MB";
    }

    private String formatDuration(long totalSeconds) {
        long hours = totalSeconds / 3600;
        long minutes = (totalSeconds % 3600) / 60;
        long seconds = totalSeconds % 60;
        if (hours > 0) return hours + "h " + minutes + "m";
        if (minutes > 0) return minutes + "m " + seconds + "s";
        return seconds + "s";
    }

    private void refreshHome(HostSnapshot snapshot, boolean allowAnimation) {
        if (!activePage.equals("Home") || statusText == null) return;
        String state;
        String label;
        int color;
        if (!snapshot.error.isEmpty()) {
            state = "error";
            label = "Server error";
            color = palette.red;
        } else if (snapshot.starting) {
            state = "starting";
            label = "Starting Paisa…";
            color = palette.purple;
        } else if (!snapshot.running) {
            state = "stopped";
            label = "Not running";
            color = palette.yellow;
        } else if (snapshot.syncing) {
            state = "syncing";
            label = "Sync in progress";
            color = palette.purple;
        } else if (snapshot.busy) {
            state = "busy";
            label = "Running · Active";
            color = palette.purple;
        } else {
            state = "running";
            label = "Running";
            color = palette.green;
        }

        statusText.setText(label);
        statusDot.setTextColor(color);
        if (statusBar != null) {
            boolean animate = allowAnimation && statusBarInitialized && !state.equals(lastRenderedState);
            statusBar.setStatus(label, color, animate);
            statusBar.setVisibility(preferences().getBoolean("show_status_bar", true) ? View.VISIBLE : View.GONE);
            statusBarInitialized = true;
        }
        lastRenderedState = state;

        String detail = !snapshot.error.isEmpty() ? snapshot.error
                : snapshot.starting ? "Preparing the server and syncing the journal…"
                : snapshot.running ? "Paisa Host · Port " + snapshot.port
                : "Start Paisa to make your finance dashboard available.";
        statusDetailText.setText(detail);

        if (snapshot.running) {
            long now = android.os.SystemClock.elapsedRealtime();
            if (cachedLanAddress.isEmpty() || now - lastLanAddressRefresh > 30000) {
                cachedLanAddress = lanAddress(snapshot.port);
                lastLanAddressRefresh = now;
            }
            addressText.setText("On this device  http://127.0.0.1:" + snapshot.port + "\nOn this network  " + cachedLanAddress);
        } else {
            addressText.setText("Server addresses will appear when Paisa is running.");
        }
        folderText.setText(preferences().getString(PREF_FOLDER, "No data folder selected"));
        if (snapshot.running || snapshot.starting) {
            cpuValue.setText(snapshot.cpu);
            memoryValue.setText(snapshot.memory);
            uptimeValue.setText(snapshot.uptime);
        } else {
            cpuValue.setText("—");
            memoryValue.setText("—");
            uptimeValue.setText("—");
        }
        if (serverActionButton != null) {
            serverActionButton.setText(snapshot.running || snapshot.starting ? "Stop Server" : "Start Server");
            serverActionButton.setEnabled(true);
        }
        if (restartButton != null) restartButton.setEnabled(snapshot.running || snapshot.starting);
        if (openButton != null) openButton.setEnabled(snapshot.running);
    }

    private String lastRenderedState = "";

    private void refreshLogs() {
        if (logsText == null || !activePage.equals("Logs")) return;
        String all = cleanLogs(preferences().getString("server_log", ""));
        String query = logsSearch == null || logsSearch.getText() == null ? "" : logsSearch.getText().toString().trim().toLowerCase(Locale.ROOT);
        if (!query.isEmpty()) {
            StringBuilder filtered = new StringBuilder();
            for (String line : all.split("\\r?\\n")) {
                if (line.toLowerCase(Locale.ROOT).contains(query)) filtered.append(line).append('\n');
            }
            all = filtered.toString();
        }
        logsText.setText(all.isEmpty() ? "No matching server output." : all);
    }

    private String cleanLogs(String raw) {
        StringBuilder clean = new StringBuilder();
        for (String line : raw.split("\\r?\\n")) {
            String visible = line.replaceAll("\\x1B\\[[0-?]*[ -/]*[@-~]", "")
                    .replaceAll("\\s+clientIP=.*$", "");
            if (!visible.trim().isEmpty()) clean.append(visible).append('\n');
        }
        return clean.toString();
    }

    private void copyLogs() {
        String value = cleanLogs(preferences().getString("server_log", ""));
        ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        clipboard.setPrimaryClip(ClipData.newPlainText("Paisa Host logs", value));
        showMessage("Host logs copied.");
    }

    private void clearLogs() {
        startService(new Intent(this, PaisaService.class).setAction(PaisaService.ACTION_CLEAR_LOGS));
        refreshLogs();
    }

    private int currentPort() {
        return preferences().getInt("server_port", DEFAULT_PORT);
    }

    private void savePort() {
        String raw = portInput.getText().toString().trim();
        try {
            int port = Integer.parseInt(raw);
            if (port < MIN_PORT || port > MAX_PORT) throw new NumberFormatException();
            preferences().edit().putInt("server_port", port).apply();
            showMessage("Port saved. It will be used the next time the server starts.");
        } catch (NumberFormatException error) {
            portInput.setError("Enter a port from " + MIN_PORT + " to " + MAX_PORT);
        }
    }

    private void performServerAction(String action) {
        if (action.equals(PaisaService.ACTION_START) || action.equals(PaisaService.ACTION_RESTART)) {
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                pendingAction = action;
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQUEST_NOTIFICATIONS);
                return;
            }
            String folder = preferences().getString(PREF_FOLDER, null);
            if (folder == null) {
                chooseFolder();
                return;
            }
            Intent intent = new Intent(this, PaisaService.class).setAction(action);
            intent.putExtra(PaisaService.EXTRA_CONFIG_PATH, new File(folder, "paisa.yaml").getAbsolutePath());
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent); else startService(intent);
        } else {
            startService(new Intent(this, PaisaService.class).setAction(PaisaService.ACTION_STOP));
        }
        refreshHome(getCurrentSnapshot(false), false);
    }

    private void toggleServer() {
        android.content.SharedPreferences prefs = preferences();
        boolean running = prefs.getBoolean("server_running", false);
        boolean starting = prefs.getBoolean("server_starting", false);
        performServerAction(running || starting ? PaisaService.ACTION_STOP : PaisaService.ACTION_START);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_NOTIFICATIONS) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                performServerAction(pendingAction);
            } else {
                showMessage("Allow notifications so Android can show the server's running status.");
            }
        }
    }

    private void openPaisa() {
        int port = preferences().getBoolean("server_running", false)
                ? preferences().getInt("active_server_port", currentPort()) : currentPort();
        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("http://127.0.0.1:" + port)));
    }

    private void chooseFolder() {
        if (preferences().getBoolean("server_running", false) || preferences().getBoolean("server_starting", false)) {
            showMessage("Stop the server before changing its data folder.");
            return;
        }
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
            if (Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager()) openFolderPicker();
            else showMessage("Paisa needs shared-folder access so Syncthing and the server use the same files.");
            return;
        }
        if (requestCode != REQUEST_FOLDER || resultCode != RESULT_OK || data == null || data.getData() == null) return;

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
            preferences().edit().putString(PREF_FOLDER, folder.getAbsolutePath()).apply();
            renderPage();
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
                        preferences().edit().putString(PREF_FOLDER, folder.getAbsolutePath()).apply();
                        renderPage();
                    } catch (Exception error) {
                        showMessage("Could not create the journal: " + error.getMessage());
                    }
                })
                .show();
    }

    private String lanAddress(int port) {
        try {
            for (NetworkInterface network : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                for (java.net.InetAddress address : Collections.list(network.getInetAddresses())) {
                    if (address instanceof Inet4Address && !address.isLoopbackAddress() && !address.isLinkLocalAddress()) {
                        return "http://" + address.getHostAddress() + ":" + port;
                    }
                }
            }
        } catch (Exception ignored) { }
        return "Connect the phone to Wi-Fi to show its network address.";
    }

    private void showMessage(String message) {
        new android.app.AlertDialog.Builder(this).setMessage(message).setPositiveButton("OK", null).show();
    }
}
