package com.ale.kuntur;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.ByteArrayInputStream;

/** Abre un artefacto aislado: puede tener botones y cálculos, pero no ve tus chats, tu llave ni internet. */
public class ArtifactActivity extends Activity {
    static String html = "";
    static String id = "x";
    private WebView web;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (html.isEmpty()) {
            finish();
            return;
        }
        web = new WebView(this);
        web.setBackgroundColor(Color.WHITE);
        setContentView(web);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setTextZoom(100);
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                String p = String.valueOf(u.getPath());
                if ("kuntur.local".equals(u.getHost()) && (p.startsWith("/fonts") || p.startsWith("/lib/")))
                    return MainActivity.asset(ArtifactActivity.this, p);
                String sc = String.valueOf(u.getScheme());
                if (sc.equals("data") || sc.equals("blob")) return null;
                return new WebResourceResponse("text/plain", "UTF-8", 403, "No", null,
                        new ByteArrayInputStream(new byte[0]));
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                String sc = String.valueOf(r.getUrl().getScheme());
                if (r.hasGesture() && (sc.equals("https") || sc.equals("http"))) {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, r.getUrl()));
                    } catch (Exception ignored) { }
                }
                return true;
            }
        });
        web.loadDataWithBaseURL("https://a" + id + ".artefacto.local/", html, "text/html", "UTF-8", null);
    }

    @Override
    protected void onDestroy() {
        if (web != null) web.destroy();
        super.onDestroy();
    }
}
