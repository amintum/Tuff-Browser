package com.tuff.browser;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.widget.PopupWindow;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.text.Editable;
import android.text.TextWatcher;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.switchmaterial.SwitchMaterial;
import com.tuff.browser.download.DownloadManagerSheet;
import com.tuff.browser.download.DownloadService;
import com.tuff.browser.download.FileUtils;
import com.tuff.browser.search.CornerEngineSwitcherDialog;
import com.tuff.browser.search.OnboardingDialog;
import com.tuff.browser.search.PermissionsOnboardingDialog;
import com.tuff.browser.search.SearchEngine;
import com.tuff.browser.search.SearchEngineManager;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import android.app.Dialog;
import android.view.Window;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.ViewGroup;
import com.tuff.browser.tab.TabManager;
import com.tuff.browser.tab.TabModel;
import com.tuff.browser.tab.TabSheetDialog;
import com.tuff.browser.tab.SavedTab;
import com.tuff.browser.tab.TabStateStore;
import android.graphics.Bitmap;
import android.webkit.WebSettings;
import com.tuff.browser.history.HistoryDbHelper;
import com.tuff.browser.history.HistoryItem;
import com.tuff.browser.download.DownloadRepository;
import com.tuff.browser.util.Prefs;
import com.tuff.browser.util.ShortcutModel;
import com.tuff.browser.web.TuffChromeClient;
import com.tuff.browser.web.TuffWebClient;
import com.tuff.browser.web.TuffWebView;

public class MainActivity extends AppCompatActivity implements TabManager.TabListener {

    private Prefs prefs;
    private SearchEngineManager engineManager;
    private TabManager tabManager;

    private FrameLayout webViewContainer;
    private ImageView ivTabPreview;
    private boolean isColdStartActive = true;
    private ProgressBar progressBar;
    private SwipeRefreshLayout swipeRefreshLayout;

    private LinearLayout rootLayout;
    private LinearLayout containerOmnibar;
    private View omnibarDivider;
    private EditText etOmnibox;
    private View btnTabs;
    private TextView tvTabsCount;
    private View btnMenu;

    // In-page search bar
    private LinearLayout containerFindInPage;
    private EditText etFindInPage;
    private TextView tvFindMatchCount;
    private ImageView btnFindPrev;
    private ImageView btnFindNext;
    private ImageView btnFindClose;

    // Native Homepage Views
    private ScrollView containerHomepage;
    private EditText etHomeSearch;
    private View btnHomeAddShortcut;
    private View btnHomeDownloads;
    private View btnHomeFire;
    private LinearLayout layoutHomeShortcuts;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        prefs = new Prefs(this);
        engineManager = new SearchEngineManager(this);
        tabManager = new TabManager(this);
        tabManager.setListener(this);

        initViews();
        clearInputFocus();
        setupListeners();
        setupSystemBars();
        applySearchBarPosition();
        checkNetworkStatus();

        handleIncomingIntent(getIntent(), true);

        // Check first launch
        if (prefs.isFirstLaunch()) {
            showOnboarding();
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIncomingIntent(intent, false);
    }

    private void handleIncomingIntent(Intent intent, boolean isColdStart) {
        if (isColdStart && tabManager.getTabs().isEmpty()) {
            List<SavedTab> savedTabs = prefs.getSavedOpenTabs();
            if (!savedTabs.isEmpty()) {
                for (SavedTab st : savedTabs) {
                    tabManager.restoreTab(st.getUrl(), st.getTitle());
                }
                tabManager.finishRestore(prefs.getSavedActiveTabIndex());
            }
        }

        if (intent == null) {
            if (isColdStart && tabManager.getTabs().isEmpty()) {
                tabManager.createTab(engineManager.getHomeUrl());
            }
            saveCurrentTabsState();
            return;
        }

        if (intent.getBooleanExtra("open_downloads", false)) {
            new DownloadManagerSheet(this).show();
        }

        Uri data = intent.getData();
        String url = (data != null) ? data.toString().trim() : null;
        if (url == null && Intent.ACTION_SEND.equals(intent.getAction()) && "text/plain".equals(intent.getType())) {
            String sharedText = intent.getStringExtra(Intent.EXTRA_TEXT);
            if (sharedText != null && !sharedText.trim().isEmpty()) {
                url = sharedText.trim();
            }
        }

        if (url != null && !url.isEmpty()) {
            clearInputFocus();
            if (isColdStart) {
                if (tabManager.getTabs().isEmpty()) {
                    tabManager.createTab(url);
                    showHomepage(false);
                } else {
                    TabModel current = tabManager.getCurrentTab();
                    if (current != null && ("about:home".equals(current.getUrl()) || "about:blank".equals(current.getUrl()) || isHomepageVisible())) {
                        loadQueryOrUrl(url);
                    } else {
                        tabManager.createTab(url);
                        showHomepage(false);
                    }
                }
            } else {
                TabModel current = tabManager.getCurrentTab();
                if (current != null && ("about:home".equals(current.getUrl()) || "about:blank".equals(current.getUrl()) || isHomepageVisible())) {
                    loadQueryOrUrl(url);
                } else {
                    tabManager.createTab(url);
                    showHomepage(false);
                }
            }
            saveCurrentTabsState();
            return;
        }

        if (isColdStart && tabManager.getTabs().isEmpty()) {
            tabManager.createTab(engineManager.getHomeUrl());
        }
        saveCurrentTabsState();
    }

    private void saveCurrentTabsState() {
        if (prefs != null && tabManager != null) {
            prefs.saveOpenTabs(tabManager.getTabs(), tabManager.getCurrentTabIndex());
        }
    }

    private void saveActiveTabSnapshot() {
        if (tabManager == null) return;
        TuffWebView activeWv = getActiveWebView();
        TabModel current = tabManager.getCurrentTab();
        if (activeWv != null && current != null) {
            String url = current.getUrl();
            if (url != null && !url.isEmpty() && !"about:home".equals(url) && !"about:blank".equals(url) && !url.startsWith("file:///android_asset/")) {
                TabStateStore.saveTabPreview(this, activeWv);
                TabStateStore.saveWebViewState(this, activeWv);
            }
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        saveCurrentTabsState();
        saveActiveTabSnapshot();
    }

    @Override
    protected void onStop() {
        super.onStop();
        saveCurrentTabsState();
        saveActiveTabSnapshot();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (FileUtils.pendingInstallApk != null) {
            File apk = FileUtils.pendingInstallApk;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && getPackageManager().canRequestPackageInstalls()) {
                FileUtils.pendingInstallApk = null;
                if (apk.exists()) {
                    FileUtils.openDownloadedFile(this, apk, "application/vnd.android.package-archive");
                }
            } else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                FileUtils.pendingInstallApk = null;
                if (apk.exists()) {
                    FileUtils.openDownloadedFile(this, apk, "application/vnd.android.package-archive");
                }
            } else {
                FileUtils.pendingInstallApk = null;
            }
        }
    }

    private void initViews() {
        webViewContainer = findViewById(R.id.webview_container);
        ivTabPreview = findViewById(R.id.iv_tab_preview);
        progressBar = findViewById(R.id.progress_loading);
        swipeRefreshLayout = findViewById(R.id.swipe_refresh_layout);

        swipeRefreshLayout.setColorSchemeColors(ContextCompat.getColor(this, R.color.accent));
        swipeRefreshLayout.setProgressBackgroundColorSchemeColor(ContextCompat.getColor(this, R.color.surface_card));

        rootLayout = findViewById(R.id.root_layout);
        containerOmnibar = findViewById(R.id.container_omnibar);
        omnibarDivider = findViewById(R.id.omnibar_divider);
        etOmnibox = findViewById(R.id.et_omnibox);
        btnTabs = findViewById(R.id.btn_tabs);
        tvTabsCount = findViewById(R.id.tv_tabs_count);
        btnMenu = findViewById(R.id.btn_menu);

        containerHomepage = findViewById(R.id.container_homepage);
        etHomeSearch = findViewById(R.id.et_home_search);
        btnHomeAddShortcut = findViewById(R.id.btn_home_add_shortcut);
        btnHomeDownloads = findViewById(R.id.btn_home_downloads);
        btnHomeFire = findViewById(R.id.btn_home_fire);
        layoutHomeShortcuts = findViewById(R.id.layout_home_shortcuts);

        initFindInPage();
        initHomepage();
    }

    private void setupListeners() {
        setupOmnibox(etOmnibox);
        btnTabs.setOnClickListener(v -> openTabSheet());
        btnMenu.setOnClickListener(v -> openMenuSheet());

        // Swipe-down-to-refresh with circular indicator
        swipeRefreshLayout.setOnRefreshListener(() -> {
            reloadActivePage();
        });
        swipeRefreshLayout.setOnChildScrollUpCallback((parent, child) -> {
            TuffWebView wv = getActiveWebView();
            return wv != null && wv.getScrollY() > 0;
        });
    }

    private void initFindInPage() {
        containerFindInPage = findViewById(R.id.container_find_in_page);
        etFindInPage = findViewById(R.id.et_find_in_page);
        tvFindMatchCount = findViewById(R.id.tv_find_match_count);
        btnFindPrev = findViewById(R.id.btn_find_prev);
        btnFindNext = findViewById(R.id.btn_find_next);
        btnFindClose = findViewById(R.id.btn_find_close);

        etFindInPage.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                TuffWebView wv = getActiveWebView();
                if (wv == null) return;
                String query = s.toString();
                if (query.trim().isEmpty()) {
                    wv.clearMatches();
                    tvFindMatchCount.setVisibility(View.GONE);
                } else {
                    wv.findAllAsync(query);
                }
            }
            @Override public void afterTextChanged(Editable s) {}
        });

        btnFindPrev.setOnClickListener(v -> {
            TuffWebView wv = getActiveWebView();
            if (wv != null) wv.findNext(false);
        });

        btnFindNext.setOnClickListener(v -> {
            TuffWebView wv = getActiveWebView();
            if (wv != null) wv.findNext(true);
        });

        btnFindClose.setOnClickListener(v -> hideFindInPage());
    }

    private void showFindInPage() {
        containerOmnibar.setVisibility(View.GONE);
        containerFindInPage.setVisibility(View.VISIBLE);

        etFindInPage.requestFocus();
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.showSoftInput(etFindInPage, InputMethodManager.SHOW_IMPLICIT);
        }

        TuffWebView wv = getActiveWebView();
        if (wv != null) {
            wv.setFindListener((activeMatchOrdinal, numberOfMatches, isDoneCounting) -> {
                if (numberOfMatches == 0) {
                    tvFindMatchCount.setText("0/0");
                    tvFindMatchCount.setVisibility(View.VISIBLE);
                } else {
                    tvFindMatchCount.setText((activeMatchOrdinal + 1) + "/" + numberOfMatches);
                    tvFindMatchCount.setVisibility(View.VISIBLE);
                }
            });
        }
    }

    private void hideFindInPage() {
        containerFindInPage.setVisibility(View.GONE);
        containerOmnibar.setVisibility(View.VISIBLE);
        hideKeyboard(etFindInPage);
        etFindInPage.setText("");
        tvFindMatchCount.setVisibility(View.GONE);
        TuffWebView wv = getActiveWebView();
        if (wv != null) {
            wv.clearMatches();
        }
    }

    private void setupOmnibox(EditText et) {
        et.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (s != null && s.length() == 1) {
                    prefetchSearchHost();
                }
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        et.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_GO || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                String input = et.getText().toString();
                loadQueryOrUrl(input);
                clearInputFocus();
                return true;
            }
            return false;
        });
    }

    private void prefetchSearchHost() {
        new Thread(() -> {
            try {
                String template = engineManager.getActiveEngine().getSearchUrlTemplate();
                if (template != null && !template.isEmpty()) {
                    Uri uri = Uri.parse(template);
                    String host = uri.getHost();
                    if (host != null && !host.isEmpty()) {
                        // 1. Resolve DNS records in advance
                        java.net.InetAddress.getAllByName(host);

                        // 2. Warm up SSL/TLS handshake socket to eliminate initial connection latency
                        int port = (uri.getPort() > 0) ? uri.getPort() : ("https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80);
                        if ("https".equalsIgnoreCase(uri.getScheme())) {
                            javax.net.ssl.SSLSocketFactory factory = (javax.net.ssl.SSLSocketFactory) javax.net.ssl.SSLSocketFactory.getDefault();
                            try (java.net.Socket s = factory.createSocket()) {
                                s.connect(new java.net.InetSocketAddress(host, port), 1200);
                            }
                        }
                    }
                }
            } catch (Throwable ignored) {}
        }).start();
    }

    private void initHomepage() {
        if (etHomeSearch != null) {
            etHomeSearch.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                    if (s != null && s.length() == 1) {
                        prefetchSearchHost();
                    }
                }
                @Override public void afterTextChanged(Editable s) {}
            });
            etHomeSearch.setOnFocusChangeListener((v, hasFocus) -> {
                if (hasFocus && containerHomepage != null) {
                    containerHomepage.post(() -> {
                        View searchLayout = findViewById(R.id.layout_home_search);
                        if (searchLayout != null) {
                            containerHomepage.smoothScrollTo(0, searchLayout.getTop());
                        }
                    });
                }
            });
            etHomeSearch.setOnEditorActionListener((v, actionId, event) -> {
                if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_GO
                        || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                    String query = etHomeSearch.getText().toString();
                    if (!query.trim().isEmpty()) {
                        clearInputFocus();
                        loadQueryOrUrl(query);
                        return true;
                    }
                }
                return false;
            });
        }

        if (btnHomeAddShortcut != null) {
            btnHomeAddShortcut.setOnClickListener(v -> showAddShortcutDialog());
        }

        if (btnHomeDownloads != null) {
            btnHomeDownloads.setOnClickListener(v -> new DownloadManagerSheet(MainActivity.this).show());
        }

        if (btnHomeFire != null) {
            btnHomeFire.setOnClickListener(v -> showClearDataDialog());
        }

        renderHomepageShortcuts();
    }

    private void showHomepage(boolean visible) {
        if (containerHomepage != null) {
            containerHomepage.setVisibility(visible ? View.VISIBLE : View.GONE);
        }
        if (swipeRefreshLayout != null) {
            swipeRefreshLayout.setVisibility(visible ? View.GONE : View.VISIBLE);
        }
        if (visible) {
            if (etHomeSearch != null) {
                etHomeSearch.setText("");
            }
            renderHomepageShortcuts();
        }
    }

    private boolean isHomepageVisible() {
        return containerHomepage != null && containerHomepage.getVisibility() == View.VISIBLE;
    }

    private void renderHomepageShortcuts() {
        if (layoutHomeShortcuts == null) return;
        layoutHomeShortcuts.removeAllViews();

        List<ShortcutModel> shortcuts = prefs.getHomepageShortcuts();
        for (ShortcutModel shortcut : shortcuts) {
            View itemView = getLayoutInflater().inflate(R.layout.item_home_shortcut, layoutHomeShortcuts, false);
            TextView tvInitials = itemView.findViewById(R.id.tv_shortcut_initials);
            if (tvInitials != null) {
                tvInitials.setText(shortcut.getInitials());
            }

            itemView.setOnClickListener(v -> {
                loadQueryOrUrl(shortcut.getUrl());
            });

            itemView.setOnLongClickListener(v -> {
                showRemoveShortcutDialog(shortcut);
                return true;
            });

            layoutHomeShortcuts.addView(itemView);
        }
    }

    private void showAddShortcutDialog() {
        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(R.layout.dialog_add_shortcut);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int width = (int) (getResources().getDisplayMetrics().widthPixels * 0.90);
            dialog.getWindow().setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
        }

        EditText etName = dialog.findViewById(R.id.et_shortcut_name);
        EditText etUrl = dialog.findViewById(R.id.et_shortcut_url);
        View btnCancel = dialog.findViewById(R.id.btn_shortcut_cancel);
        View btnSave = dialog.findViewById(R.id.btn_shortcut_save);

        btnCancel.setOnClickListener(v -> dialog.dismiss());
        btnSave.setOnClickListener(v -> {
            String name = etName != null ? etName.getText().toString().trim() : "";
            String url = etUrl != null ? etUrl.getText().toString().trim() : "";
            if (url.isEmpty()) {
                Toast.makeText(MainActivity.this, "URL cannot be empty", Toast.LENGTH_SHORT).show();
                return;
            }
            if (name.isEmpty()) {
                try {
                    Uri parsed = Uri.parse(url.startsWith("http") ? url : "https://" + url);
                    name = parsed.getHost() != null ? parsed.getHost() : "Site";
                } catch (Exception e) {
                    name = "Site";
                }
            }

            List<ShortcutModel> list = prefs.getHomepageShortcuts();
            list.add(new ShortcutModel(String.valueOf(System.currentTimeMillis()), name, url));
            prefs.saveHomepageShortcuts(list);
            renderHomepageShortcuts();
            dialog.dismiss();
            Toast.makeText(MainActivity.this, "Shortcut added", Toast.LENGTH_SHORT).show();
        });

        dialog.show();
    }

    private void showRemoveShortcutDialog(ShortcutModel shortcut) {
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle("Remove Shortcut")
            .setMessage("Remove \"" + shortcut.getTitle() + "\" from homepage?")
            .setPositiveButton("Remove", (d, w) -> {
                List<ShortcutModel> list = prefs.getHomepageShortcuts();
                List<ShortcutModel> updated = new ArrayList<>();
                for (ShortcutModel m : list) {
                    if (!m.getId().equals(shortcut.getId())) {
                        updated.add(m);
                    }
                }
                prefs.saveHomepageShortcuts(updated);
                renderHomepageShortcuts();
                Toast.makeText(MainActivity.this, "Shortcut removed", Toast.LENGTH_SHORT).show();
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    private void loadQueryOrUrl(String input) {
        if (input == null || input.trim().isEmpty() || "about:home".equalsIgnoreCase(input.trim())) {
            navigateHome();
            return;
        }
        // If not already on homepage, immediately hide homepage;
        // If on homepage, keep it visible while loading to avoid black/blank screen flash.
        if (!isHomepageVisible()) {
            showHomepage(false);
        } else {
            // Show top progress bar immediately for visual feedback
            if (progressBar != null) {
                progressBar.setProgress(10);
                progressBar.setVisibility(View.VISIBLE);
            }
        }
        String resolved = engineManager.resolveInput(input);
        updateOmniboxText(resolved);
        TuffWebView wv = getActiveWebView();
        if (wv != null) {
            TabModel current = tabManager.getCurrentTab();
            if (current != null && hasPageBehindHomepage()) {
                current.setPendingClearHistory(true);
            }
            wv.loadUrl(resolved);
        }
    }

    private boolean hasPageBehindHomepage() {
        if (!isHomepageVisible()) return false;
        TuffWebView wv = getActiveWebView();
        if (wv == null) return false;
        String url = wv.getUrl();
        return url != null && !url.isEmpty() && !"about:blank".equals(url) && !"about:home".equals(url);
    }

    private void navigateHome() {
        showHomepage(true);
        TabModel current = tabManager.getCurrentTab();
        if (current != null) {
            current.setUrl("about:home");
            current.setTitle("Tuff Browser");
        }
        updateOmniboxText("about:home");
    }

    private void handleBack() {
        if (containerFindInPage != null && containerFindInPage.getVisibility() == View.VISIBLE) {
            hideFindInPage();
            return;
        }
        if (isHomepageVisible()) {
            super.onBackPressed();
            return;
        }
        TuffWebView wv = getActiveWebView();
        if (wv != null && wv.canGoBack()) {
            wv.goBack();
        } else {
            navigateHome();
        }
    }

    private void handleForward() {
        TuffWebView wv = getActiveWebView();
        if (wv != null && wv.canGoForward()) {
            wv.goForward();
        }
    }

    @Override
    public void onBackPressed() {
        handleBack();
    }

    private static final int REQUEST_CODE_ESSENTIAL_PERMISSIONS = 102;

    private void showOnboarding() {
        OnboardingDialog dialog = new OnboardingDialog(this, engineManager, prefs, engine -> {
            showPermissionsOnboarding();
        });
        dialog.show();
    }

    private void showPermissionsOnboarding() {
        PermissionsOnboardingDialog dialog = new PermissionsOnboardingDialog(this, new PermissionsOnboardingDialog.OnPermissionRequestListener() {
            @Override
            public void onRequestPermissions() {
                requestEssentialPermissions();
                if (isHomepageVisible()) {
                    navigateHome();
                }
            }

            @Override
            public void onDismissed() {
                if (isHomepageVisible()) {
                    navigateHome();
                }
            }
        });
        dialog.show();
    }

    private void requestEssentialPermissions() {
        List<String> perms = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                perms.add(Manifest.permission.POST_NOTIFICATIONS);
            }
        }
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.Q) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                perms.add(Manifest.permission.WRITE_EXTERNAL_STORAGE);
            }
        }
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.S_V2) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                perms.add(Manifest.permission.READ_EXTERNAL_STORAGE);
            }
        }

        if (!perms.isEmpty()) {
            ActivityCompat.requestPermissions(this, perms.toArray(new String[0]), REQUEST_CODE_ESSENTIAL_PERMISSIONS);
        }
    }

    private void checkNetworkStatus() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm != null) {
            Network active = cm.getActiveNetwork();
            NetworkCapabilities caps = (active != null) ? cm.getNetworkCapabilities(active) : null;
            boolean connected = (caps != null) && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
            if (!connected) {
                View root = findViewById(R.id.root_layout);
                if (root != null) {
                    Snackbar snackbar = Snackbar.make(root, "Internet connection is restricted or unavailable.", Snackbar.LENGTH_LONG);
                    snackbar.setAction("Settings", v -> {
                        try {
                            Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                            intent.setData(Uri.parse("package:" + getPackageName()));
                            startActivity(intent);
                        } catch (Exception ignored) {
                            startActivity(new Intent(Settings.ACTION_WIRELESS_SETTINGS));
                        }
                    });
                    snackbar.setActionTextColor(ContextCompat.getColor(this, R.color.accent));
                    snackbar.show();
                }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                try {
                    cm.registerDefaultNetworkCallback(new ConnectivityManager.NetworkCallback() {
                        @Override
                        public void onAvailable(@NonNull Network network) {
                            runOnUiThread(() -> {
                                TuffWebView wv = getActiveWebView();
                                if (wv != null) {
                                    String url = wv.getUrl();
                                    if (url != null && url.startsWith("file:///android_asset/offline.html")) {
                                        Uri uri = Uri.parse(url);
                                        String target = uri.getQueryParameter("target");
                                        if (target != null && !target.isEmpty()) {
                                            wv.loadUrl(target);
                                        }
                                    }
                                }
                            });
                        }
                    });
                } catch (Exception ignored) {}
            }
        }
    }

    private void openCornerEngineSwitcher() {
        CornerEngineSwitcherDialog dialog = new CornerEngineSwitcherDialog(this, engineManager, newEngine -> {
            // If user is currently on the native homepage, just stay on homepage and inform user
            if (isHomepageVisible()) {
                Toast.makeText(this, "Search engine set to " + newEngine.getName(), Toast.LENGTH_SHORT).show();
                return;
            }

            TuffWebView wv = getActiveWebView();
            if (wv == null) return;

            String currentUrl = wv.getUrl();
            EditText activeEt = getActiveOmnibox();
            String currentInput = (activeEt != null) ? activeEt.getText().toString().trim() : "";

            // 1. If currently on a search engine results page, switch query to new engine immediately
            String query = engineManager.extractSearchQuery(currentUrl);
            if (query != null && !query.isEmpty()) {
                String newSearchUrl = engineManager.buildSearchUrl(query);
                wv.loadUrl(newSearchUrl);
                return;
            }

            // 2. If the user had typed an unsubmitted query in the search box
            if (!currentInput.isEmpty() && !currentInput.startsWith("http://") && !currentInput.startsWith("https://") && !currentInput.equals("about:home")) {
                loadQueryOrUrl(currentInput);
                return;
            }

            // 3. If currently on a home page, blank page, or search engine home page, navigate to home cleanly
            if (currentUrl == null || "about:blank".equals(currentUrl) || "about:home".equals(currentUrl) || engineManager.isSearchEnginePage(currentUrl)) {
                navigateHome();
                Toast.makeText(this, "Default engine: " + newEngine.getName(), Toast.LENGTH_SHORT).show();
                return;
            }

            // 4. Otherwise user is browsing regular site (e.g. github.com)
            Toast.makeText(this, "Default engine: " + newEngine.getName(), Toast.LENGTH_SHORT).show();
        });
        dialog.show();
    }

    private void setupSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        getWindow().setNavigationBarColor(ContextCompat.getColor(this, R.color.surface_card));
        WindowInsetsControllerCompat controller = WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        if (controller != null) {
            controller.setAppearanceLightStatusBars(false);
            controller.setAppearanceLightNavigationBars(false);
        }

        if (rootLayout != null) {
            ViewCompat.setOnApplyWindowInsetsListener(rootLayout, (v, windowInsets) -> {
                Insets systemBars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());
                Insets ime = windowInsets.getInsets(WindowInsetsCompat.Type.ime());

                int topInset = systemBars.top;
                int bottomInset = Math.max(ime.bottom, systemBars.bottom);
                int leftInset = systemBars.left;
                int rightInset = systemBars.right;

                v.setPadding(leftInset, topInset, rightInset, bottomInset);

                if (ime.bottom > 0 && etHomeSearch != null && etHomeSearch.hasFocus() && containerHomepage != null) {
                    containerHomepage.post(() -> {
                        View searchLayout = findViewById(R.id.layout_home_search);
                        if (searchLayout != null) {
                            containerHomepage.smoothScrollTo(0, searchLayout.getTop());
                        }
                    });
                }

                return windowInsets;
            });
        }
    }

    private void applySearchBarPosition() {
        boolean isTop = Prefs.POSITION_TOP.equals(prefs.getSearchBarPosition());
        rootLayout.removeView(containerOmnibar);
        if (isTop) {
            rootLayout.addView(containerOmnibar, 0);
            if (omnibarDivider != null) omnibarDivider.setVisibility(View.GONE);
            getWindow().setStatusBarColor(ContextCompat.getColor(this, R.color.surface_card));
        } else {
            rootLayout.addView(containerOmnibar);
            if (omnibarDivider != null) omnibarDivider.setVisibility(View.VISIBLE);
            getWindow().setStatusBarColor(ContextCompat.getColor(this, R.color.primary_dark));
        }
    }

    private EditText getActiveOmnibox() {
        return etOmnibox;
    }

    private TuffWebView getActiveWebView() {
        TabModel current = tabManager.getCurrentTab();
        return current != null ? current.getWebView() : null;
    }

    // --- Tab Management ---

    @Override
    public void onTabSwitched(TabModel tab, int index) {
        clearInputFocus();
        webViewContainer.removeAllViews();
        TuffWebView webView = tab.getWebView();
        if (webView.getParent() != null) {
            ((FrameLayout) webView.getParent()).removeView(webView);
        }
        webViewContainer.addView(webView);
        attachWebViewCallbacks(tab);

        String url = tab.getUrl();
        if ("about:home".equals(url) || "about:blank".equals(url) || url == null || url.isEmpty()) {
            hideTabPreview();
            navigateHome();
        } else {
            showHomepage(false);
            if (webView.getUrl() == null) {
                if (isColdStartActive && tab.isRestored()) {
                    showTabPreviewIfAvailable();
                    // Load from cache first for zero reload delay
                    webView.getSettings().setCacheMode(WebSettings.LOAD_CACHE_ELSE_NETWORK);
                    boolean restored = TabStateStore.restoreWebViewState(this, webView);
                    if (!restored) {
                        webView.loadUrl(url);
                    }
                } else {
                    hideTabPreview();
                    webView.loadUrl(url);
                }
            }
            updateOmniboxText(url);
        }
        saveCurrentTabsState();
    }

    @Override
    public void onTabCountChanged(int count) {
        if (tvTabsCount != null) tvTabsCount.setText(String.valueOf(count));
    }

    private void attachWebViewCallbacks(TabModel tab) {
        TuffWebView wv = tab.getWebView();

        wv.setWebViewClient(new TuffWebClient(this, new TuffWebClient.Callback() {
            @Override
            public void onUrlChanged(String url) {
                tab.setUrl(url);
                if (tabManager.getCurrentTab() == tab) {
                    updateOmniboxText(url);
                }
            }

            @Override
            public void onPageStarted(String url) {
                tab.setUrl(url);
                if (tabManager.getCurrentTab() != tab) return;
                if ("about:home".equals(url)) {
                    showHomepage(true);
                    progressBar.setVisibility(View.INVISIBLE);
                } else {
                    progressBar.setVisibility(View.VISIBLE);
                }
                updateOmniboxText(url);
            }

            @Override
            public void onPageCommitVisible(String url) {
                // First paint ready: smoothly switch from homepage to webview with ZERO blank screen flash
                if (tabManager.getCurrentTab() == tab) {
                    if (!"about:home".equals(url)) {
                        showHomepage(false);
                    }
                    hideTabPreview();
                }
                wv.getSettings().setCacheMode(WebSettings.LOAD_DEFAULT);
            }

            @Override
            public void onPageFinished(String url) {
                tab.setUrl(url);
                if (tab.isPendingClearHistory()) {
                    tab.setPendingClearHistory(false);
                    wv.clearHistory();
                }
                if (tabManager.getCurrentTab() == tab) {
                    progressBar.setVisibility(View.INVISIBLE);
                    if (swipeRefreshLayout != null) {
                        swipeRefreshLayout.setRefreshing(false);
                    }
                    if (isColdStartActive) {
                        hideTabPreview();
                    }
                    if ("about:home".equals(url)) {
                        showHomepage(true);
                    } else {
                        showHomepage(false);
                    }
                    updateOmniboxText(url);
                }
                if (url != null && !url.isEmpty() && !"about:home".equals(url) && !"about:blank".equals(url) && !url.startsWith("file:///android_asset/")) {
                    String title = tab.getTitle();
                    HistoryDbHelper.getInstance(MainActivity.this).addOrUpdateHistory(title, url);
                }
                saveCurrentTabsState();
            }

            @Override
            public void onTitleUpdated(String title) {
                tab.setTitle(title);
                String url = tab.getUrl();
                if (url != null && !url.isEmpty() && !"about:home".equals(url) && !"about:blank".equals(url) && !url.startsWith("file:///android_asset/")) {
                    HistoryDbHelper.getInstance(MainActivity.this).addOrUpdateHistory(title, url);
                }
                saveCurrentTabsState();
            }
        }));

        wv.setWebChromeClient(new TuffChromeClient(new TuffChromeClient.Callback() {
            @Override
            public void onProgressChanged(int progress) {
                if (tabManager.getCurrentTab() == tab) {
                    progressBar.setProgress(progress);
                    if (progress >= 100) {
                        progressBar.setVisibility(View.INVISIBLE);
                    } else {
                        progressBar.setVisibility(View.VISIBLE);
                    }
                    // If page reaches >= 25% loaded, ensure homepage is hidden
                    String currentTabUrl = tab.getUrl();
                    if (progress >= 25 && !"about:home".equals(currentTabUrl)) {
                        showHomepage(false);
                    }
                }
            }

            @Override
            public void onReceivedTitle(String title) {
                tab.setTitle(title);
            }
        }));

        // Built-in Downloader listener
        wv.setDownloadListener((url, userAgent, contentDisposition, mimetype, contentLength) -> {
            startDownloadWithPermissionCheck(url, userAgent, contentDisposition, mimetype);
        });

        wv.setOnLinkLongPressListener((view, url) -> showLinkOptionsPopup(view, url));
    }

    private void showLinkOptionsPopup(TuffWebView wv, String url) {
        View popupView = LayoutInflater.from(this).inflate(R.layout.popup_link_options, null);
        PopupWindow popup = new PopupWindow(popupView,
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true);
        popup.setOutsideTouchable(true);
        popup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        popup.setElevation(8 * getResources().getDisplayMetrics().density);
        popup.setOnDismissListener(() -> {
            if (rootLayout != null) rootLayout.post(this::clearInputFocus);
        });

        popupView.findViewById(R.id.link_open_new_tab).setOnClickListener(v -> {
            popup.dismiss();
            tabManager.createTab(url);
            clearInputFocus();
            saveCurrentTabsState();
        });
        popupView.findViewById(R.id.link_open_background).setOnClickListener(v -> {
            popup.dismiss();
            TabModel bgTab = tabManager.createTabInBackground(url);
            bgTab.setUrl(url);
            attachWebViewCallbacks(bgTab);
            bgTab.getWebView().loadUrl(url);
            clearInputFocus();
            saveCurrentTabsState();
        });
        popupView.findViewById(R.id.link_copy).setOnClickListener(v -> {
            popup.dismiss();
            ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard != null) {
                clipboard.setPrimaryClip(ClipData.newPlainText("link", url));
                Toast.makeText(this, "Link copied", Toast.LENGTH_SHORT).show();
            }
        });

        DisplayMetrics dm = getResources().getDisplayMetrics();
        popupView.measure(
                View.MeasureSpec.makeMeasureSpec(dm.widthPixels, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(dm.heightPixels, View.MeasureSpec.AT_MOST));
        int width = popupView.getMeasuredWidth();
        int height = popupView.getMeasuredHeight();
        int x = Math.min(Math.max((int) wv.getLastTouchX(), 0), Math.max(dm.widthPixels - width, 0));
        int y = Math.min(Math.max((int) wv.getLastTouchY(), 0), Math.max(dm.heightPixels - height, 0));
        popup.showAtLocation(wv, Gravity.TOP | Gravity.START, x, y);
    }

    private static final int REQUEST_CODE_POST_NOTIFICATIONS = 101;
    private String[] pendingDownloadArgs = null;

    private void startDownloadWithPermissionCheck(String url, String userAgent, String contentDisposition, String mimeType) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                pendingDownloadArgs = new String[]{url, userAgent, contentDisposition, mimeType};
                ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQUEST_CODE_POST_NOTIFICATIONS);
                return;
            }
        }
        enqueueDownloadWithFeedback(url, userAgent, contentDisposition, mimeType);
    }

    private void enqueueDownloadWithFeedback(String url, String userAgent, String contentDisposition, String mimeType) {
        DownloadService.enqueue(MainActivity.this, url, userAgent, contentDisposition, mimeType);
        showDownloadStartedSnackbar();
    }

    private void showDownloadStartedSnackbar() {
        View root = findViewById(R.id.root_layout);
        if (root != null) {
            Snackbar snackbar = Snackbar.make(root, R.string.download_started, Snackbar.LENGTH_LONG);
            snackbar.setAction(R.string.see_details, v -> {
                new DownloadManagerSheet(MainActivity.this).show();
            });
            snackbar.setActionTextColor(ContextCompat.getColor(MainActivity.this, R.color.accent));
            snackbar.show();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_CODE_POST_NOTIFICATIONS) {
            if (pendingDownloadArgs != null) {
                enqueueDownloadWithFeedback(pendingDownloadArgs[0], pendingDownloadArgs[1], pendingDownloadArgs[2], pendingDownloadArgs[3]);
                pendingDownloadArgs = null;
            }
        }
    }

    private void reloadActivePage() {
        TuffWebView wv = getActiveWebView();
        if (wv != null) {
            String currentUrl = wv.getUrl();
            if (currentUrl != null && currentUrl.startsWith("file:///android_asset/offline.html")) {
                Uri uri = Uri.parse(currentUrl);
                String target = uri.getQueryParameter("target");
                if (target != null && !target.isEmpty()) {
                    wv.loadUrl(target);
                    return;
                }
            }
            wv.reload();
        } else if (swipeRefreshLayout != null) {
            swipeRefreshLayout.setRefreshing(false);
        }
    }

    private void updateOmniboxText(String url) {
        if (etOmnibox != null) {
            String text;
            if (url == null || "about:blank".equals(url) || "about:home".equals(url)) {
                text = "";
            } else if (url.startsWith("file:///android_asset/offline.html")) {
                Uri uri = Uri.parse(url);
                String target = uri.getQueryParameter("target");
                text = target != null ? target : "";
            } else {
                text = url;
            }
            if (!text.contentEquals(etOmnibox.getText())) {
                etOmnibox.setText(text);
            }
        }
    }

    private void openTabSheet() {
        TabSheetDialog dialog = new TabSheetDialog(this, tabManager, new TabSheetDialog.TabActionListener() {
            @Override
            public void onTabSelected(int index) {
                tabManager.switchTab(index);
            }

            @Override
            public void onNewTabRequested() {
                tabManager.createTab("about:blank");
                navigateHome();
            }

            @Override
            public void onCloseAllTabs() {
                tabManager.closeAllTabs();
                navigateHome();
                saveCurrentTabsState();
            }
        });
        dialog.show();
    }

    // --- Action Menu Sheet ---

    private void openMenuSheet() {
        BottomSheetDialog menuDialog = new BottomSheetDialog(this);
        View view = getLayoutInflater().inflate(R.layout.dialog_menu, null);
        menuDialog.setContentView(view);

        TuffWebView wv = getActiveWebView();

        // Quick Navigation Actions in Top Bar
        ImageButton btnBack = view.findViewById(R.id.menu_quick_back);
        if (btnBack != null) {
            boolean canBack = wv != null && wv.canGoBack();
            btnBack.setEnabled(canBack);
            btnBack.setAlpha(canBack ? 1.0f : 0.4f);
            btnBack.setOnClickListener(v -> {
                if (wv != null && wv.canGoBack()) {
                    wv.goBack();
                }
                menuDialog.dismiss();
            });
        }

        ImageButton btnFwd = view.findViewById(R.id.menu_quick_forward);
        if (btnFwd != null) {
            boolean canFwd = (wv != null && wv.canGoForward()) || hasPageBehindHomepage();
            btnFwd.setEnabled(canFwd);
            btnFwd.setAlpha(canFwd ? 1.0f : 0.4f);
            btnFwd.setOnClickListener(v -> {
                if (hasPageBehindHomepage() && wv != null) {
                    String url = wv.getUrl();
                    TabModel tab = tabManager.getCurrentTab();
                    if (tab != null) {
                        tab.setUrl(url);
                        String title = wv.getTitle();
                        if (title != null && !title.isEmpty()) tab.setTitle(title);
                    }
                    showHomepage(false);
                    if (url != null) updateOmniboxText(url);
                } else if (wv != null && wv.canGoForward()) {
                    wv.goForward();
                }
                menuDialog.dismiss();
            });
        }

        ImageButton btnZoomOut = view.findViewById(R.id.menu_quick_zoom_out);
        if (btnZoomOut != null) {
            btnZoomOut.setOnClickListener(v -> {
                if (wv != null) {
                    wv.zoomOutText();
                    showZoomToast(wv.getTextZoomLevel());
                }
            });
        }

        ImageButton btnZoomIn = view.findViewById(R.id.menu_quick_zoom_in);
        if (btnZoomIn != null) {
            btnZoomIn.setOnClickListener(v -> {
                if (wv != null) {
                    wv.zoomInText();
                    showZoomToast(wv.getTextZoomLevel());
                }
            });
        }

        ImageButton btnDesktop = view.findViewById(R.id.menu_quick_desktop);
        if (btnDesktop != null && wv != null) {
            updateDesktopHighlight(btnDesktop, wv.isDesktopMode());
            btnDesktop.setOnClickListener(v -> {
                boolean newState = !wv.isDesktopMode();
                wv.setDesktopMode(newState);
                updateDesktopHighlight(btnDesktop, newState);
            });
        }

        ImageButton btnDownloadPage = view.findViewById(R.id.menu_quick_download_page);
        if (btnDownloadPage != null) {
            btnDownloadPage.setOnClickListener(v -> {
                menuDialog.dismiss();
                downloadCurrentPage();
            });
        }

        ImageButton btnFire = view.findViewById(R.id.menu_quick_fire);
        if (btnFire != null) {
            btnFire.setOnClickListener(v -> {
                menuDialog.dismiss();
                showClearDataDialog();
            });
        }

        ImageButton btnRefresh = view.findViewById(R.id.menu_quick_refresh);
        if (btnRefresh != null) {
            btnRefresh.setOnClickListener(v -> {
                menuDialog.dismiss();
                reloadActivePage();
            });
        }

        ImageButton btnFindInPage = view.findViewById(R.id.menu_quick_find_in_page);
        if (btnFindInPage != null) {
            btnFindInPage.setOnClickListener(v -> {
                menuDialog.dismiss();
                showFindInPage();
            });
        }

        // Search Bar Position Toggle
        TextView tvPos = view.findViewById(R.id.tv_current_position);
        boolean isTop = Prefs.POSITION_TOP.equals(prefs.getSearchBarPosition());
        if (tvPos != null) {
            tvPos.setText(isTop ? R.string.position_top : R.string.position_bottom);
        }
        view.findViewById(R.id.menu_item_position).setOnClickListener(v -> {
            String newPos = isTop ? Prefs.POSITION_BOTTOM : Prefs.POSITION_TOP;
            prefs.setSearchBarPosition(newPos);
            applySearchBarPosition();
            menuDialog.dismiss();
        });

        // Search Engine Selection
        View itemEngine = view.findViewById(R.id.menu_item_search_engine);
        TextView tvEngine = view.findViewById(R.id.tv_current_engine);
        if (tvEngine != null) {
            tvEngine.setText(engineManager.getActiveEngine().getName());
        }
        if (itemEngine != null) {
            itemEngine.setOnClickListener(v -> {
                menuDialog.dismiss();
                openCornerEngineSwitcher();
            });
        }

        // History
        View itemHistory = view.findViewById(R.id.menu_item_history);
        if (itemHistory != null) {
            itemHistory.setOnClickListener(v -> {
                menuDialog.dismiss();
                showHistoryDialog();
            });
        }

        // Downloads
        view.findViewById(R.id.menu_item_downloads).setOnClickListener(v -> {
            menuDialog.dismiss();
            new DownloadManagerSheet(MainActivity.this).show();
        });

        // About
        View itemAbout = view.findViewById(R.id.menu_item_about);
        if (itemAbout != null) {
            itemAbout.setOnClickListener(v -> {
                menuDialog.dismiss();
                showAboutDialog();
            });
        }

        menuDialog.show();
    }

    private void showAboutDialog() {
        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(R.layout.dialog_about);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int width = (int) (getResources().getDisplayMetrics().widthPixels * 0.90);
            dialog.getWindow().setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
        }

        View btnDev = dialog.findViewById(R.id.btn_about_dev);
        if (btnDev != null) {
            btnDev.setOnClickListener(v -> {
                dialog.dismiss();
                loadQueryOrUrl("https://github.com/amintum");
            });
        }

        View btnRepo = dialog.findViewById(R.id.btn_about_repo);
        if (btnRepo != null) {
            btnRepo.setOnClickListener(v -> {
                dialog.dismiss();
                loadQueryOrUrl("https://github.com/amintum/Tuff-Browser");
            });
        }

        View btnClose = dialog.findViewById(R.id.btn_about_close);
        if (btnClose != null) {
            btnClose.setOnClickListener(v -> dialog.dismiss());
        }

        dialog.show();
    }

    private Toast currentZoomToast;

    private void showZoomToast(int zoomLevel) {
        if (currentZoomToast != null) {
            currentZoomToast.cancel();
        }
        currentZoomToast = Toast.makeText(this, zoomLevel + "% zoom", Toast.LENGTH_SHORT);
        currentZoomToast.show();
    }

    private void updateDesktopHighlight(ImageButton btn, boolean isDesktop) {
        if (btn == null) return;
        if (isDesktop) {
            btn.setBackgroundResource(R.drawable.bg_active_pill);
            btn.setColorFilter(0xFF4DA3FF);
        } else {
            btn.setBackgroundResource(android.R.color.transparent);
            btn.setColorFilter(0xFFB0B0B0);
        }
    }

    private void downloadCurrentPage() {
        TuffWebView wv = getActiveWebView();
        if (wv != null) {
            String currentUrl = wv.getUrl();
            if (currentUrl != null && !currentUrl.isEmpty() && !"about:blank".equals(currentUrl)) {
                String title = wv.getTitle();
                if (title == null || title.trim().isEmpty()) title = "webpage";
                String safeName = title.replaceAll("[^a-zA-Z0-9_.-]", "_");
                if (!safeName.endsWith(".html") && !safeName.endsWith(".htm")) safeName += ".html";
                startDownloadWithPermissionCheck(currentUrl, wv.getSettings().getUserAgentString(), "attachment; filename=\"" + safeName + "\"", "text/html");
            } else {
                Toast.makeText(this, "No page to download", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void showHistoryDialog() {
        TuffWebView wv = getActiveWebView();
        if (wv == null) return;

        BottomSheetDialog historyDialog = new BottomSheetDialog(this);
        View view = getLayoutInflater().inflate(R.layout.dialog_history, null);
        historyDialog.setContentView(view);

        TextView tvNoHistory = view.findViewById(R.id.tv_no_history);
        androidx.recyclerview.widget.RecyclerView rvHistory = view.findViewById(R.id.rv_history);
        View btnClear = view.findViewById(R.id.btn_clear_history);

        List<HistoryItem> items = HistoryDbHelper.getInstance(this).getHistory(200);

        if (items.isEmpty()) {
            tvNoHistory.setVisibility(View.VISIBLE);
            rvHistory.setVisibility(View.GONE);
        } else {
            tvNoHistory.setVisibility(View.GONE);
            rvHistory.setVisibility(View.VISIBLE);
            rvHistory.setLayoutManager(new androidx.recyclerview.widget.LinearLayoutManager(this));

            rvHistory.setAdapter(new androidx.recyclerview.widget.RecyclerView.Adapter<androidx.recyclerview.widget.RecyclerView.ViewHolder>() {
                @NonNull
                @Override
                public androidx.recyclerview.widget.RecyclerView.ViewHolder onCreateViewHolder(@NonNull android.view.ViewGroup parent, int viewType) {
                    View itemV = getLayoutInflater().inflate(R.layout.item_history, parent, false);
                    return new androidx.recyclerview.widget.RecyclerView.ViewHolder(itemV) {};
                }

                @Override
                public void onBindViewHolder(@NonNull androidx.recyclerview.widget.RecyclerView.ViewHolder holder, int position) {
                    HistoryItem item = items.get(position);
                    TextView title = holder.itemView.findViewById(R.id.tv_history_title);
                    TextView url = holder.itemView.findViewById(R.id.tv_history_url);
                    String itemTitle = item.getTitle();
                    title.setText((itemTitle != null && !itemTitle.isEmpty()) ? itemTitle : item.getUrl());
                    url.setText(item.getUrl());
                    holder.itemView.setOnClickListener(v -> {
                        historyDialog.dismiss();
                        loadQueryOrUrl(item.getUrl());
                    });
                }

                @Override
                public int getItemCount() {
                    return items.size();
                }
            });
        }

        btnClear.setOnClickListener(v -> {
            HistoryDbHelper.getInstance(this).clearHistory();
            wv.clearHistory();
            historyDialog.dismiss();
            Toast.makeText(MainActivity.this, "History cleared", Toast.LENGTH_SHORT).show();
        });

        historyDialog.show();
    }

    private void showTabPreviewIfAvailable() {
        if (ivTabPreview != null) {
            Bitmap preview = TabStateStore.getTabPreview(this);
            if (preview != null) {
                ivTabPreview.setImageBitmap(preview);
                ivTabPreview.setVisibility(View.VISIBLE);
            }
        }
    }

    private void hideTabPreview() {
        isColdStartActive = false;
        TabStateStore.clearState(this);
        if (ivTabPreview != null && ivTabPreview.getVisibility() == View.VISIBLE) {
            ivTabPreview.animate()
                    .alpha(0f)
                    .setDuration(200)
                    .withEndAction(() -> {
                        ivTabPreview.setVisibility(View.GONE);
                        ivTabPreview.setAlpha(1f);
                        ivTabPreview.setImageBitmap(null);
                    })
                    .start();
        }
    }

    private void hideKeyboard(View view) {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(view.getWindowToken(), 0);
        }
    }

    private void clearInputFocus() {
        if (etOmnibox != null) etOmnibox.clearFocus();
        if (etHomeSearch != null) etHomeSearch.clearFocus();
        if (rootLayout != null) {
            rootLayout.requestFocus();
            hideKeyboard(rootLayout);
        }
    }

    private void showClearDataDialog() {
        View dialogView = getLayoutInflater().inflate(R.layout.dialog_fire_confirm, null);
        androidx.appcompat.app.AlertDialog dialog = new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setView(dialogView)
            .create();

        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }

        dialogView.findViewById(R.id.btn_fire_cancel).setOnClickListener(v -> dialog.dismiss());
        dialogView.findViewById(R.id.btn_fire_confirm).setOnClickListener(v -> {
            dialog.dismiss();
            clearAllBrowserData();
        });

        dialog.show();
    }

    private void clearAllBrowserData() {
        android.webkit.CookieManager cookieManager = android.webkit.CookieManager.getInstance();
        cookieManager.removeAllCookies(null);
        cookieManager.flush();

        android.webkit.WebStorage.getInstance().deleteAllData();
        android.webkit.GeolocationPermissions.getInstance().clearAll();

        for (com.tuff.browser.tab.TabModel tab : tabManager.getTabs()) {
            if (tab.getWebView() != null) {
                tab.getWebView().clearCache(true);
                tab.getWebView().clearHistory();
                tab.getWebView().clearFormData();
                tab.getWebView().clearSslPreferences();
            }
        }

        HistoryDbHelper.getInstance(this).clearHistory();
        DownloadRepository.getInstance().clearAll();
        prefs.clearSavedOpenTabs();
        TabStateStore.clearState(this);
        hideTabPreview();

        tabManager.closeAllTabs();
        navigateHome();
        updateOmniboxText("");

        try {
            clearDirectory(getCacheDir());
            clearDirectory(getCodeCacheDir());
            java.io.File extCache = getExternalCacheDir();
            if (extCache != null) clearDirectory(extCache);
        } catch (Throwable ignored) {}

        Toast.makeText(this, "All browsing data cleared", Toast.LENGTH_SHORT).show();
    }

    private void clearDirectory(java.io.File dir) {
        if (dir != null && dir.isDirectory()) {
            java.io.File[] files = dir.listFiles();
            if (files != null) {
                for (java.io.File f : files) {
                    if (f.isDirectory()) clearDirectory(f);
                    f.delete();
                }
            }
        }
    }
}
