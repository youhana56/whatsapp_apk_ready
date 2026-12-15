package com.ecu.focuswa;

import android.app.Dialog;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.getcapacitor.BridgeActivity;
import org.json.JSONArray;
import org.json.JSONObject;

public class MainActivity extends BridgeActivity {
    private Dialog waDialog;
    private WebView waWebView;
    private Handler timerHandler = new Handler(Looper.getMainLooper());
    private Runnable timerRunnable;
    private int remainingSeconds = 300;
    private int elapsedSeconds = 0;
    private String currentFilterJson = "{\"filterMode\":\"hide\",\"contacts\":[]}";

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WebView mainWv = this.bridge.getWebView();
        mainWv.addJavascriptInterface(new FocusBridge(), "FocusWA");
    }

    public class FocusBridge {
        @JavascriptInterface
        public void syncSettings(String json) {
            currentFilterJson = json;
            runOnUiThread(() -> applyWhatsAppFilter());
        }

        @JavascriptInterface
        public void openWhatsApp(int maxSeconds, String filterJson) {
            currentFilterJson = filterJson;
            remainingSeconds = Math.max(30, maxSeconds);
            elapsedSeconds = 0;
            runOnUiThread(() -> showWhatsAppOverlay());
        }
    }

    private void showWhatsAppOverlay() {
        if (waDialog != null && waDialog.isShowing()) return;

        waDialog = new Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#1C1917"));

        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setPadding(24, 18, 24, 18);
        topBar.setBackgroundColor(Color.parseColor("#292524"));
        topBar.setGravity(Gravity.CENTER_VERTICAL);

        TextView timerText = new TextView(this);
        timerText.setTextColor(Color.parseColor("#FDBA74"));
        timerText.setTextSize(14f);
        timerText.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView qrBtn = new TextView(this);
        qrBtn.setText("↻ QR / Reload");
        qrBtn.setTextColor(Color.WHITE);
        qrBtn.setBackgroundColor(Color.parseColor("#2F6F4E"));
        qrBtn.setPadding(20, 10, 20, 10);
        qrBtn.setOnClickListener(v -> { if (waWebView != null) waWebView.reload(); });

        TextView closeBtn = new TextView(this);
        closeBtn.setText("Lock & Exit");
        closeBtn.setTextColor(Color.WHITE);
        closeBtn.setBackgroundColor(Color.parseColor("#C2410C"));
        closeBtn.setPadding(20, 10, 20, 10);
        closeBtn.setOnClickListener(v -> closeWhatsAppOverlay());

        topBar.addView(timerText);
        topBar.addView(qrBtn);
        topBar.addView(closeBtn);

        waWebView = new WebView(this);
        waWebView.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        WebSettings ws = waWebView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setDatabaseEnabled(true);
        ws.setUseWideViewPort(true);
        ws.setLoadWithOverviewMode(true);
        ws.setBuiltInZoomControls(true);
        ws.setDisplayZoomControls(false);
        ws.setUserAgentString("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36");

        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(waWebView, true);

        waWebView.addJavascriptInterface(new WaDomBridge(), "FocusWADom");
        waWebView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                applyWhatsAppFilter();
            }
        });
        waWebView.loadUrl("https://web.whatsapp.com/");

        root.addView(topBar);
        root.addView(waWebView);
        waDialog.setContentView(root);
        waDialog.setOnDismissListener(d -> { stopOverlayTimer(); int secs = elapsedSeconds; elapsedSeconds = 0; if (secs > 0) bridge.getWebView().evaluateJavascript("window.onNativeSessionEnded && window.onNativeSessionEnded(" + secs + ");", null); });
        waDialog.show();

        timerRunnable = new Runnable() {
            @Override
            public void run() {
                if (remainingSeconds <= 0) {
                    closeWhatsAppOverlay();
                    return;
                }
                int m = remainingSeconds / 60;
                int s = remainingSeconds % 60;
                timerText.setText(String.format("FocusWA Timer: %02d:%02d left", m, s));
                remainingSeconds--;
                elapsedSeconds++;
                if (elapsedSeconds % 3 == 0) applyWhatsAppFilter();
                timerHandler.postDelayed(this, 1000);
            }
        };
        timerHandler.post(timerRunnable);
    }

    public class WaDomBridge {
        @JavascriptInterface
        public void hideContact(String name) {
            runOnUiThread(() -> {
                String safe = name.replace("'", "\\'");
                bridge.getWebView().evaluateJavascript("window.onNativeHideContact && window.onNativeHideContact('" + safe + "');", null);
            });
        }
    }

    private void applyWhatsAppFilter() {
        if (waWebView == null) return;
        String safeJson = currentFilterJson.replace("\\", "\\\\").replace("'", "\\'");
        String js = "(function(){"
            + "try {"
            + "  var cfg = JSON.parse('" + safeJson + "');"
            + "  var list = (cfg.contacts || []).map(function(x){return x.toLowerCase().trim();});"
            + "  var rows = document.querySelectorAll('#pane-side [role=\"listitem\"], #pane-side [role=\"row\"]');"
            + "  rows.forEach(function(row){"
            + "    var titleEl = row.querySelector('span[title]');"
            + "    if (!titleEl) return;"
            + "    var name = (titleEl.getAttribute('title') || '').trim();"
            + "    var low = name.toLowerCase();"
            + "    var match = list.some(function(item){ return item && low.indexOf(item) !== -1; });"
            + "    var shouldHide = (cfg.filterMode === 'allow') ? (list.length > 0 && !match) : match;"
            + "    row.style.display = shouldHide ? 'none' : '';"
            + "    if (!row.querySelector('.fwa-x-btn')) {"
            + "      var btn = document.createElement('button');"
            + "      btn.className = 'fwa-x-btn';"
            + "      btn.textContent = '✕';"
            + "      btn.style.cssText = 'position:absolute;right:8px;top:8px;z-index:99;background:#C2410C;color:#fff;border:none;border-radius:99px;width:22px;height:22px;font-size:12px;font-weight:bold;cursor:pointer;';"
            + "      btn.onclick = function(e){ e.stopPropagation(); e.preventDefault(); row.style.display='none'; if(window.FocusWADom) window.FocusWADom.hideContact(name); };"
            + "      row.style.position = 'relative';"
            + "      row.appendChild(btn);"
            + "    }"
            + "  });"
            + "} catch(err) {}"
            + "})();";
        waWebView.evaluateJavascript(js, null);
    }

    private void stopOverlayTimer() {
        if (timerRunnable != null) timerHandler.removeCallbacks(timerRunnable);
    }

    private void closeWhatsAppOverlay() {
        stopOverlayTimer();
        if (waDialog != null && waDialog.isShowing()) waDialog.dismiss();
    }
}