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
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.UUID;

public class MainActivity extends Activity {
    private WebView wv;
    private String lastFingerprint = "";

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
        public String httpRequest(String method, String urlStr, String headersJson, String body) {
            try {
                HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
                conn.setRequestMethod(method);
                conn.setConnectTimeout(20000);
                conn.setReadTimeout(20000);

                if (headersJson != null && !headersJson.isEmpty()) {
                    JSONObject h = new JSONObject(headersJson);
                    Iterator<String> keys = h.keys();
                    while (keys.hasNext()) {
                        String k = keys.next();
                        conn.setRequestProperty(k, h.getString(k));
                    }
                }

                if (body != null && !body.isEmpty() && !method.equals("GET")) {
                    conn.setDoOutput(true);
                    if (conn.getRequestProperty("Content-Type") == null)
                        conn.setRequestProperty("Content-Type", "application/json");
                    try (OutputStream os = conn.getOutputStream()) {
                        os.write(body.getBytes(StandardCharsets.UTF_8));
                    }
                }

                int code = conn.getResponseCode();
                BufferedReader br = new BufferedReader(new InputStreamReader(
                        code >= 400 ? conn.getErrorStream() : conn.getInputStream(), StandardCharsets.UTF_8));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
                br.close();

                JSONObject res = new JSONObject();
                res.put("status", code);
                res.put("body", sb.toString());
                return res.toString();
            } catch (Exception e) {
                JSONObject res = new JSONObject();
                try { res.put("status", 0); res.put("body", "ERR: " + e.getMessage()); } catch (Exception ignored) {}
                return res.toString();
            }
        }

        @JavascriptInterface
        public void startCaptcha(String siteKey, String rqdata) {
            String html =
                "<!doctype html><html><head><meta charset='utf-8'><meta name='viewport' content='width=device-width,initial-scale=1'>" +
                "<style>body{background:#0e0e0e;color:#ddd;font-family:monospace;padding:16px;text-align:center}" +
                "h2{color:#38a8f5}.box{background:#fff;border-radius:12px;padding:16px;margin-top:16px}</style></head><body>" +
                "<h2>Solve hCaptcha</h2><p>Complete the captcha below — token will return automatically.</p>" +
                "<div class='box'><div class='h-captcha' data-sitekey='" + siteKey + "'" +
                (rqdata != null && !rqdata.isEmpty() ? " data-rqdata='" + rqdata + "'" : "") +
                " data-callback='onCaptcha'></div></div>" +
                "<script src='https://js.hcaptcha.com/1/api.js' async defer></script>" +
                "<script>function onCaptcha(token){ if(window.AndroidBridge) AndroidBridge.captchaSolved(token); }</script>" +
                "</body></html>";

            final String encoded = html.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "");
            runOnUiThread(() -> wv.loadUrl("data:text/html;charset=utf-8," + android.net.Uri.encode(html)));
        }

        @JavascriptInterface
        public void captchaSolved(final String token) {
            final String safe = token == null ? "" : token.replace("\\", "\\\\").replace("\"", "\\\"");
            runOnUiThread(() -> wv.evaluateJavascript(
                "(function(){ if(window.__onCaptchaToken) window.__onCaptchaToken(\"" + safe + "\"); })();", null));
        }

        @JavascriptInterface
        public void backToApp() {
            runOnUiThread(() -> wv.loadUrl("file:///android_asset/index.html"));
        }
    }
}
