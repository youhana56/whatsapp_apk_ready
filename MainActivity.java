package com.ecu.focuswa;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {
    private static final int FILE_CHOOSER_REQ = 2026;
    private ValueCallback<Uri[]> filePathCallback;

    private Dialog waDialog;
    private WebView waWebView;
    private Handler timerHandler = new Handler(Looper.getMainLooper());
    private Runnable timerRunnable;
    private Runnable nativeWarnRunnable;
    private Runnable nativeEndRunnable;
    private int remainingSeconds = 300;
    private int elapsedSeconds = 0;
    private String currentFilterJson = "{\"filterMode\":\"hide\",\"contacts\":[]}";

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WebView mainWv = this.bridge.getWebView();
        mainWv.addJavascriptInterface(new FocusBridge(), "FocusWA");
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == FILE_CHOOSER_REQ) {
            if (filePathCallback != null) {
                Uri[] results = null;
                if (resultCode == Activity.RESULT_OK && data != null) {
                    ClipData clip = data.getClipData();
                    if (clip != null && clip.getItemCount() > 0) {
                        results = new Uri[clip.getItemCount()];
                        for (int i = 0; i < clip.getItemCount(); i++) {
                            results[i] = clip.getItemAt(i).getUri();
                        }
                    } else if (data.getData() != null) {
                        results = new Uri[]{ data.getData() };
                    }
                }
                filePathCallback.onReceiveValue(results);
                filePathCallback = null;
            }
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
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

        @JavascriptInterface
        public void openNativeWhatsApp(int maxSeconds, boolean strictMode, String phone) {
            int secs = Math.max(30, maxSeconds);
            runOnUiThread(() -> launchNativeWhatsAppApp(secs, strictMode, phone));
        }
    }

    private void cancelNativeTimers() {
        if (nativeWarnRunnable != null) timerHandler.removeCallbacks(nativeWarnRunnable);
        if (nativeEndRunnable != null) timerHandler.removeCallbacks(nativeEndRunnable);
    }

    private void launchNativeWhatsAppApp(int maxSeconds, boolean strictMode, String phone) {
        cancelNativeTimers();
        boolean launched = false;
        String digits = (phone == null) ? "" : phone.replaceAll("[^0-9]", "");
        try {
            if (!digits.isEmpty()) {
                Intent chatIntent = new Intent(Intent.ACTION_VIEW, Uri.parse("https://api.whatsapp.com/send?phone=" + digits));
                chatIntent.setPackage("com.whatsapp");
                if (chatIntent.resolveActivity(getPackageManager()) == null) {
                    chatIntent.setPackage(null);
                }
                startActivity(chatIntent);
                launched = true;
            } else {
                Intent launch = getPackageManager().getLaunchIntentForPackage("com.whatsapp");
                if (launch == null) {
                    launch = getPackageManager().getLaunchIntentForPackage("com.whatsapp.w4b");
                }
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(launch);
                    launched = true;
                }
            }
        } catch (Exception e) {
            Toast.makeText(this, "Cannot open WhatsApp: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }

        if (!launched) {
            try {
                Intent waUri = new Intent(Intent.ACTION_VIEW, Uri.parse("whatsapp://send"));
                waUri.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(waUri);
                launched = true;
            } catch (Exception ignored) {}
        }

        if (!launched) {
            Toast.makeText(this, "WhatsApp mobile app not found! Install WhatsApp or tap Web Fallback.", Toast.LENGTH_LONG).show();
            return;
        }

        Toast.makeText(this, "FocusWA: " + (maxSeconds / 60) + "m timer started" + (strictMode ? " (Strict Mode)" : ""), Toast.LENGTH_SHORT).show();

        if (maxSeconds > 60) {
            nativeWarnRunnable = () -> Toast.makeText(MainActivity.this, "FocusWA: 1 minute left!", Toast.LENGTH_LONG).show();
            timerHandler.postDelayed(nativeWarnRunnable, (maxSeconds - 60) * 1000L);
        }

        nativeEndRunnable = () -> {
            bridge.getWebView().evaluateJavascript("window.onNativeSessionEnded && window.onNativeSessionEnded(" + maxSeconds + ");", null);
            if (strictMode) {
                Intent back = new Intent(MainActivity.this, MainActivity.class);
                back.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                startActivity(back);
                Toast.makeText(MainActivity.this, "FocusWA Strict Mode: Time is up!", Toast.LENGTH_LONG).show();
            } else {
                Toast.makeText(MainActivity.this, "FocusWA: Session time ended.", Toast.LENGTH_LONG).show();
            }
        };
        timerHandler.postDelayed(nativeEndRunnable, maxSeconds * 1000L);
    }

    private void showWhatsAppOverlay() {
        if (waDialog != null && waDialog.isShowing()) return;

        waDialog = new Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#1C1917"));

        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setPadding(16, 14, 16, 14);
        topBar.setBackgroundColor(Color.parseColor("#292524"));
        topBar.setGravity(Gravity.CENTER_VERTICAL);

        TextView timerText = new TextView(this);
        timerText.setTextColor(Color.parseColor("#FDBA74"));
        timerText.setTextSize(13f);
        timerText.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView attachBtn = new TextView(this);
        attachBtn.setText("File");
        attachBtn.setTextColor(Color.WHITE);
        attachBtn.setBackgroundColor(Color.parseColor("#0F766E"));
        attachBtn.setPadding(16, 10, 16, 10);
        attachBtn.setOnClickListener(v -> triggerAttachDocument());

        TextView qrBtn = new TextView(this);
        qrBtn.setText("QR");
        qrBtn.setTextColor(Color.WHITE);
        qrBtn.setBackgroundColor(Color.parseColor("#2F6F4E"));
        qrBtn.setPadding(16, 10, 16, 10);
        qrBtn.setOnClickListener(v -> { if (waWebView != null) waWebView.reload(); });

        TextView closeBtn = new TextView(this);
        closeBtn.setText("Exit");
        closeBtn.setTextColor(Color.WHITE);
        closeBtn.setBackgroundColor(Color.parseColor("#C2410C"));
        closeBtn.setPadding(16, 10, 16, 10);
        closeBtn.setOnClickListener(v -> closeWhatsAppOverlay());

        topBar.addView(timerText);
        topBar.addView(attachBtn);
        topBar.addView(qrBtn);
        topBar.addView(closeBtn);

        waWebView = new WebView(this);
        waWebView.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        WebSettings ws = waWebView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setDatabaseEnabled(true);
        ws.setAllowFileAccess(true);
        ws.setAllowContentAccess(true);
        ws.setUseWideViewPort(true);
        ws.setLoadWithOverviewMode(true);
        ws.setBuiltInZoomControls(true);
        ws.setDisplayZoomControls(false);
        ws.setUserAgentString("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36");

        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(waWebView, true);

        waWebView.addJavascriptInterface(new WaDomBridge(), "FocusWADom");
        waWebView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView webView, ValueCallback<Uri[]> callback, FileChooserParams fileChooserParams) {
                if (filePathCallback != null) {
                    filePathCallback.onReceiveValue(null);
                }
                filePathCallback = callback;
                try {
                    Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    intent.addCategory(Intent.CATEGORY_OPENABLE);
                    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                    String[] accepts = (fileChooserParams != null) ? fileChooserParams.getAcceptTypes() : null;
                    boolean isMediaOnly = (accepts != null && accepts.length > 0 && accepts[0] != null
                            && accepts[0].contains("image") && !accepts[0].contains("*") && !accepts[0].contains("pdf"));
                    intent.setType(isMediaOnly ? "image/*" : "*/*");
                    intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                    startActivityForResult(intent, FILE_CHOOSER_REQ);
                    return true;
                } catch (Exception e) {
                    try {
                        Intent fallback = new Intent(Intent.ACTION_GET_CONTENT);
                        fallback.addCategory(Intent.CATEGORY_OPENABLE);
                        fallback.setType("*/*");
                        fallback.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                        startActivityForResult(Intent.createChooser(fallback, "Select File"), FILE_CHOOSER_REQ);
                        return true;
                    } catch (Exception ex) {
                        filePathCallback = null;
                        Toast.makeText(MainActivity.this, "Cannot open file picker: " + ex.getMessage(), Toast.LENGTH_SHORT).show();
                        return false;
                    }
                }
            }
        });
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
        waDialog.setOnDismissListener(d -> {
            stopOverlayTimer();
            int secs = elapsedSeconds;
            elapsedSeconds = 0;
            if (secs > 0) {
                bridge.getWebView().evaluateJavascript("window.onNativeSessionEnded && window.onNativeSessionEnded(" + secs + ");", null);
            }
        });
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
                timerText.setText(String.format("FocusWA %02d:%02d", m, s));
                remainingSeconds--;
                elapsedSeconds++;
                if (elapsedSeconds % 3 == 0) applyWhatsAppFilter();
                timerHandler.postDelayed(this, 1000);
            }
        };
        timerHandler.post(timerRunnable);
    }

    private void triggerAttachDocument() {
        if (waWebView == null) return;
        String js = "(function(){"
            + "var btn = document.querySelector('button[aria-label=\"Attach\"], [data-icon=\"plus\"], [data-icon=\"attach-menu-plus\"]');"
            + "if (btn) { btn.click(); }"
            + "setTimeout(function(){"
            + "  var docBtn = document.querySelector('[data-icon=\"attach-document\"], [aria-label*=\"Document\"], li[role=\"menuitem\"] span[data-icon*=\"document\"]');"
            + "  if (docBtn) { var p = docBtn.closest('li, button, div[role=\"button\"]') || docBtn; p.click(); return; }"
            + "  var all = Array.prototype.slice.call(document.querySelectorAll('input[type=\"file\"]'));"
            + "  var docInp = document.querySelector('input[type=\"file\"][accept=\"*\"]') || all.filter(function(el){ var a = el.getAttribute('accept') || ''; return a === '*' || a.indexOf('pdf') !== -1 || a.indexOf('image') === -1; })[0] || all[0];"
            + "  if (docInp) { docInp.click(); }"
            + "}, 550);"
            + "})();";
        waWebView.evaluateJavascript(js, null);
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
            + "      btn.textContent = 'X';"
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
