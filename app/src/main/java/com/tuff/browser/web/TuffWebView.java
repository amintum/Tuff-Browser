package com.tuff.browser.web;

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.util.AttributeSet;
import android.util.DisplayMetrics;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.webkit.CookieManager;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebView.HitTestResult;

public class TuffWebView extends WebView {

    public interface OnLinkLongPressListener {
        void onLinkLongPress(TuffWebView view, String url);
    }

    public static final String DESKTOP_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36";
    private String defaultMobileUA;
    private boolean isDesktopMode = false;
    private int currentTextZoom = 100;
    private float lastTouchX;
    private float lastTouchY;

    private OnLinkLongPressListener linkLongPressListener;
    private final Handler longPressHandler = new Handler(Looper.getMainLooper());
    private int touchSlop;
    private float downX;
    private float downY;
    private boolean gestureActive;
    private boolean touchMoved;
    private boolean swallowUntilUp;
    private boolean longPressHandled;
    private int touchGeneration;
    private MotionEvent downEvent;
    private final Handler hrefHandler = new Handler(Looper.getMainLooper(), msg -> {
        if (msg.arg1 != touchGeneration || touchMoved) return true;
        Bundle data = msg.getData();
        String link = data != null ? data.getString("url") : null;
        if (isHttpLink(link)) {
            handleLinkLongPress(link);
        }
        return true;
    });

    private final Runnable longPressRunnable = new Runnable() {
        @Override
        public void run() {
            if (!gestureActive || touchMoved || linkLongPressListener == null) return;
            HitTestResult result = getHitTestResult();
            if (result != null && (result.getType() == HitTestResult.ANCHOR_TYPE
                    || result.getType() == HitTestResult.IMAGE_ANCHOR_TYPE)) {
                String link = result.getExtra();
                if (isHttpLink(link)) {
                    handleLinkLongPress(link);
                    return;
                }
            }
            Message msg = Message.obtain(hrefHandler);
            msg.arg1 = touchGeneration;
            requestFocusNodeHref(msg);
        }
    };

    public TuffWebView(Context context) {
        super(context);
        init();
    }

    public TuffWebView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void init() {
        WebSettings settings = getSettings();
        this.defaultMobileUA = settings.getUserAgentString();

        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(true);

        // Zoom controls
        settings.setSupportZoom(true);
        settings.setBuiltInZoomControls(true);
        settings.setDisplayZoomControls(false); // Hide ugly overlay buttons

        // Viewport
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);

        // Performance & loading optimizations
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        settings.setRenderPriority(WebSettings.RenderPriority.HIGH);
        settings.setEnableSmoothTransition(true);
        settings.setGeolocationEnabled(false);

        // Hardware acceleration hints
        setFocusable(true);
        setFocusableInTouchMode(true);

        // Dark mode defaults
        setBackgroundColor(0xFF14171E);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                settings.setForceDark(WebSettings.FORCE_DARK_ON);
            } catch (Throwable ignored) {}
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            try {
                settings.setAlgorithmicDarkeningAllowed(true);
            } catch (Throwable ignored) {}
        }

        // Mixed content
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            settings.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true);
        }
        CookieManager.getInstance().setAcceptCookie(true);
    }

    public void setOnLinkLongPressListener(OnLinkLongPressListener listener) {
        this.linkLongPressListener = listener;
    }

    private static boolean isHttpLink(String url) {
        return url != null && (url.startsWith("http://") || url.startsWith("https://"));
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        if (touchSlop == 0) {
            touchSlop = ViewConfiguration.get(getContext()).getScaledTouchSlop();
        }
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (downEvent != null) downEvent.recycle();
                downEvent = MotionEvent.obtain(event);
                downX = event.getRawX();
                downY = event.getRawY();
                lastTouchX = downX;
                lastTouchY = downY;
                gestureActive = true;
                touchMoved = false;
                swallowUntilUp = false;
                longPressHandled = false;
                touchGeneration++;
                longPressHandler.removeCallbacks(longPressRunnable);
                longPressHandler.postDelayed(longPressRunnable, ViewConfiguration.getLongPressTimeout());
                return super.dispatchTouchEvent(event);
            case MotionEvent.ACTION_MOVE:
                if (!touchMoved && gestureActive) {
                    float dx = event.getRawX() - downX;
                    float dy = event.getRawY() - downY;
                    if (dx * dx + dy * dy > touchSlop * touchSlop) {
                        touchMoved = true;
                        longPressHandler.removeCallbacks(longPressRunnable);
                    }
                }
                if (swallowUntilUp) return true;
                return super.dispatchTouchEvent(event);
            case MotionEvent.ACTION_POINTER_DOWN:
                touchMoved = true;
                longPressHandler.removeCallbacks(longPressRunnable);
                if (swallowUntilUp) return true;
                return super.dispatchTouchEvent(event);
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                gestureActive = false;
                longPressHandler.removeCallbacks(longPressRunnable);
                if (swallowUntilUp) {
                    swallowUntilUp = false;
                    return true;
                }
                return super.dispatchTouchEvent(event);
            default:
                if (swallowUntilUp) return true;
                return super.dispatchTouchEvent(event);
        }
    }

    private void handleLinkLongPress(String url) {
        if (longPressHandled) return;
        longPressHandled = true;
        if (gestureActive) {
            swallowUntilUp = true;
            if (downEvent != null) {
                MotionEvent cancel = MotionEvent.obtain(downEvent);
                cancel.setAction(MotionEvent.ACTION_CANCEL);
                super.dispatchTouchEvent(cancel);
                cancel.recycle();
            }
        }
        if (linkLongPressListener != null) {
            linkLongPressListener.onLinkLongPress(this, url);
        }
    }

    public float getLastTouchX() {
        return lastTouchX;
    }

    public float getLastTouchY() {
        return lastTouchY;
    }

    public boolean isDesktopMode() {
        return isDesktopMode;
    }

    public void setDesktopMode(boolean enabled) {
        this.isDesktopMode = enabled;
        WebSettings settings = getSettings();
        if (enabled) {
            settings.setUserAgentString(DESKTOP_UA);
            settings.setUseWideViewPort(true);
            settings.setLoadWithOverviewMode(true);
            settings.setSupportZoom(true);
            settings.setBuiltInZoomControls(true);
        } else {
            settings.setUserAgentString(defaultMobileUA);
            settings.setUseWideViewPort(false);
            settings.setLoadWithOverviewMode(false);
        }
        setInitialScale(0);

        String currentUrl = getUrl();
        if (currentUrl != null && !currentUrl.isEmpty() && !"about:blank".equals(currentUrl)) {
            if (enabled) {
                String desktopUrl = currentUrl.replace("://m.", "://www.").replace("://mobile.", "://www.");
                if (!desktopUrl.equals(currentUrl)) {
                    loadUrl(desktopUrl);
                    return;
                }
            }
            reload();
        }
    }

    public void applyDesktopViewport() {
        if (!isDesktopMode) return;
        evaluateJavascript(
            "(function() {" +
            "  var meta = document.querySelector('meta[name=\"viewport\"]');" +
            "  if (meta) {" +
            "    meta.setAttribute('content', 'width=1024');" +
            "  } else {" +
            "    meta = document.createElement('meta');" +
            "    meta.name = 'viewport';" +
            "    meta.content = 'width=1024';" +
            "    if (document.head) document.head.appendChild(meta);" +
            "  }" +
            "})();", null);
    }

    public int getTextZoomLevel() {
        return currentTextZoom;
    }

    public void setTextZoomLevel(int zoomPercent) {
        if (zoomPercent < 50) zoomPercent = 50;
        if (zoomPercent > 200) zoomPercent = 200;
        this.currentTextZoom = zoomPercent;
        getSettings().setTextZoom(zoomPercent);
    }

    public void zoomInText() {
        setTextZoomLevel(currentTextZoom + 15);
    }

    public void zoomOutText() {
        setTextZoomLevel(currentTextZoom - 15);
    }
}
