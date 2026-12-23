package com.he.trialclaimer;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

public class MainActivity extends Activity {
    private WebView wv;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        wv = new WebView(this);
        WebSettings s = wv.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setDatabaseEnabled(true);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        s.setUserAgentString("Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36");

        wv.addJavascriptInterface(new Bridge(), "AndroidBridge");
        wv.setWebViewClient(new WebViewClient());
        wv.setWebChromeClient(new WebChromeClient());
        wv.loadUrl("file:///android_asset/index.html");
        setContentView(wv);
    }

    @Override
    public void onBackPressed() {
        if (wv.canGoBack()) wv.goBack();
        else super.onBackPressed();
    }

    public class Bridge {
        @JavascriptInterface
        public void copyText(String text) {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("account", text));
        }

        @JavascriptInterface
        public void openUrl(final String url) {
            runOnUiThread(() -> wv.loadUrl(url));
        }

        @JavascriptInterface
        public void openHome() {
            runOnUiThread(() -> wv.loadUrl("file:///android_asset/index.html"));
        }

        @JavascriptInterface
        public String httpGet(String urlStr) {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(urlStr).openConnection();
                c.setRequestMethod("GET");
                c.setConnectTimeout(15000);
                c.setReadTimeout(15000);
                c.setRequestProperty("User-Agent", "Mozilla/5.0");
                int code = c.getResponseCode();
                BufferedReader br = new BufferedReader(new InputStreamReader(
                        code >= 400 ? c.getErrorStream() : c.getInputStream(), StandardCharsets.UTF_8));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
                br.close();
                return sb.toString();
            } catch (Exception e) {
                return "ERR:" + e.getMessage();
            }
        }

        @JavascriptInterface
        public void extractToken() {
            runOnUiThread(() -> wv.evaluateJavascript(
                "(function(){ try { var t = localStorage.getItem('token'); if(!t) { if(window.AndroidBridge) AndroidBridge.onToken(''); return; } t = t.replace(/^\\\"|\\\"$/g,''); if(window.AndroidBridge) AndroidBridge.onToken(t); } catch(e){ if(window.AndroidBridge) AndroidBridge.onToken(''); } })();",
                null));
        }

        @JavascriptInterface
        public void onToken(final String token) {
            if (token == null || token.isEmpty()) {
                runOnUiThread(() -> wv.evaluateJavascript(
                    "(function(){ var el=document.getElementById('d_token'); if(el) el.value='NOT_FOUND — log in first'; })();", null));
                return;
            }
            final String safe = token.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n");
            runOnUiThread(() -> wv.evaluateJavascript(
                "(function(){ var el=document.getElementById('d_token'); if(el) el.value=\"" + safe + "\"; " +
                "var st=document.getElementById('dc_status'); if(st) st.textContent='TOKEN GRABBED: '+el.value.slice(0,28)+'...'; })();", null));
        }
    }
}
