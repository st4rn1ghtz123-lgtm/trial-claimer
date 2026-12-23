package com.he.trialclaimer;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.os.Bundle;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;

public class MainActivity extends Activity {
    private WebView appView;
    private WebView discordView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        appView = new WebView(this);
        LinearLayout.LayoutParams topLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        appView.setLayoutParams(topLp);

        discordView = new WebView(this);
        LinearLayout.LayoutParams botLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 2f);
        discordView.setLayoutParams(botLp);

        root.addView(appView);
        root.addView(discordView);
        setContentView(root);

        WebSettings as = appView.getSettings();
        as.setJavaScriptEnabled(true);
        as.setDomStorageEnabled(true);
        as.setAllowFileAccess(true);
        as.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        appView.addJavascriptInterface(new Bridge(), "AndroidBridge");
        appView.setWebViewClient(new WebViewClient());
        appView.setWebChromeClient(new WebChromeClient());
        appView.loadUrl("file:///android_asset/index.html");

        WebSettings ds = discordView.getSettings();
        ds.setJavaScriptEnabled(true);
        ds.setDomStorageEnabled(true);
        ds.setDatabaseEnabled(true);
        ds.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        ds.setUserAgentString("Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36");
        discordView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                if (url != null && url.contains("discord.com")) {
                    String grab = "(function(){" +
                        "function grab(){" +
                        "  try {" +
                        "    var t = localStorage.getItem('token');" +
                        "    if(t){ t = t.replace(/^\\\"|\\\"$/g,''); if(t && t.length > 20 && window.AndroidBridge) AndroidBridge.saveToken(t); }" +
                        "  } catch(e){}" +
                        "}" +
                        "grab(); setInterval(grab, 2000);" +
                        "})();";
                    view.evaluateJavascript(grab, null);
                }
            }
        });
        discordView.setWebChromeClient(new WebChromeClient());
        discordView.loadUrl("https://discord.com/register");
    }

    private String jsStr(String s) {
        if (s == null) s = "";
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\"";
    }

    public class Bridge {
        @JavascriptInterface
        public void copyText(String text) {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("account", text));
        }

        @JavascriptInterface
        public void openUrl(final String url) {
            runOnUiThread(() -> discordView.loadUrl(url));
        }

        @JavascriptInterface
        public void saveToken(final String token) {
            if (token == null || token.isEmpty()) return;
            final String safe = jsStr(token);
            runOnUiThread(() -> appView.evaluateJavascript(
                "(function(){ if(typeof window.__onToken==='function') window.__onToken(" + safe + "); })();", null));
        }

        @JavascriptInterface
        public void openDiscordFilled(final String email, final String display, final String username,
                                      final String password, final String day, final String month, final String year) {
            String js = "(function(){" +
                "function setNative(el,v){" +
                "  if(!el) return;" +
                "  var setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype,'value').set;" +
                "  setter.call(el,v);" +
                "  el.dispatchEvent(new Event('input',{bubbles:true}));" +
                "  el.dispatchEvent(new Event('change',{bubbles:true}));" +
                "}" +
                "function fill(){" +
                "  var inputs = document.querySelectorAll('input');" +
                "  var emailEl = document.querySelector('input[name=\"email\"]') || inputs[0];" +
                "  setNative(emailEl, " + jsStr(email) + ");" +
                "  var dispEl = document.querySelector('input[name=\"global_name\"]') || inputs[1];" +
                "  setNative(dispEl, " + jsStr(display) + ");" +
                "  var userEl = document.querySelector('input[name=\"username\"]') || inputs[2];" +
                "  setNative(userEl, " + jsStr(username) + ");" +
                "  var passEl = document.querySelector('input[name=\"password\"]');" +
                "  setNative(passEl, " + jsStr(password) + ");" +
                "  var selects = document.querySelectorAll('select');" +
                "  if(selects[0]){ selects[0].value = " + jsStr(day) + "; selects[0].dispatchEvent(new Event('change',{bubbles:true})); }" +
                "  if(selects[1]){ selects[1].value = " + jsStr(month) + "; selects[1].dispatchEvent(new Event('change',{bubbles:true})); }" +
                "  if(selects[2]){ selects[2].value = " + jsStr(year) + "; selects[2].dispatchEvent(new Event('change',{bubbles:true})); }" +
                "}" +
                "fill(); var n=0; var t=setInterval(function(){ fill(); n++; if(n>30) clearInterval(t); }, 500);" +
                "})();";
            runOnUiThread(() -> discordView.evaluateJavascript(js, null));
        }
    }
}
