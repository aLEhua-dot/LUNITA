package com.ale.kuntur;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.print.PrintAttributes;
import android.print.PrintManager;
import android.speech.RecognizerIntent;
import android.speech.tts.TextToSpeech;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Pantalla única de Kuntur: la app vive entera dentro del APK. */
public class MainActivity extends Activity {

    private static final String HOST = "kuntur.local";
    private static final int PICK = 42;
    private static final int VOICE = 43;

    private WebView web;
    private WebView printer;
    private ValueCallback<Uri[]> fileCallback;
    private TextToSpeech tts;
    private boolean ttsReady;
    private String pendingSpeech = "";
    Net net;
    volatile Live live;
    private String liveSystem;
    private boolean liveHalf;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        net = new Net(this);
        Keys.set(this, "claude", ""); // la versión anterior la pedía; ya no se usa
        web = new WebView(this);
        web.setBackgroundColor(Color.parseColor("#FFF6E9"));
        setContentView(web);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(true);
        s.setTextZoom(100);
        s.setMediaPlaybackRequiresUserGesture(false);

        web.setWebViewClient(new Local() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if (HOST.equals(u.getHost())) return false;
                String sc = String.valueOf(u.getScheme());
                if (sc.equals("about") || sc.equals("blob") || sc.equals("data")) return false;
                if (sc.equals("https") || sc.equals("http") || sc.equals("mailto") || sc.equals("tel")) {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, u));
                    } catch (Exception ignored) { }
                }
                return true;
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = cb;
                Intent pick = new Intent(Intent.ACTION_GET_CONTENT);
                pick.addCategory(Intent.CATEGORY_OPENABLE);
                String[] t = p.getAcceptTypes();
                boolean photos = t != null && t.length > 0 && t[0].startsWith("image/");
                pick.setType(photos ? "image/*" : "*/*");
                pick.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                try {
                    startActivityForResult(Intent.createChooser(pick, "Elige uno o varios"), PICK);
                } catch (Exception e) {
                    fileCallback = null;
                    return false;
                }
                return true;
            }
        });

        web.addJavascriptInterface(new Bridge(this), "KunturApp");
        web.loadUrl("https://" + HOST + "/index.html");

        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 7);
        }
    }

    /** Sirve los archivos de la app y las respuestas guardadas; nada de esto sale del celular. */
    private class Local extends WebViewClient {
        @Override
        public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
            Uri u = r.getUrl();
            if (!HOST.equals(u.getHost())) return null;
            String p = String.valueOf(u.getPath());
            Map<String, String> h = new HashMap<>();
            h.put("Access-Control-Allow-Origin", "*");
            h.put("Cache-Control", "no-store");
            try {
                InputStream in;
                if (p.matches("/r/[a-z0-9]+")) {
                    in = new FileInputStream(new File(getCacheDir(), "r-" + p.substring(3)));
                } else {
                    if (p.contains("..")) throw new Exception();
                    in = getAssets().open("www" + p);
                }
                return new WebResourceResponse(mime(p), "UTF-8", 200, "OK", h, in);
            } catch (Exception e) {
                return new WebResourceResponse("text/plain", "UTF-8", 404, "Not found", h,
                        new ByteArrayInputStream(new byte[0]));
            }
        }
    }

    private static String mime(String p) {
        if (p.endsWith(".html")) return "text/html";
        if (p.endsWith(".js")) return "text/javascript";
        if (p.endsWith(".css")) return "text/css";
        if (p.endsWith(".woff2")) return "font/woff2";
        if (p.endsWith(".svg")) return "image/svg+xml";
        return "application/octet-stream";
    }

    private void js(final String code) {
        runOnUiThread(() -> {
            if (web != null) web.evaluateJavascript(code, null);
        });
    }

    void net(String id, String type, String data) {
        js("window.__net&&__net(" + JSONObject.quote(id) + ",'" + type + "'," + JSONObject.quote(data) + ")");
    }

    void live(String type, String data) {
        js("window.__live&&__live('" + type + "'," + JSONObject.quote(data) + ")");
    }

    void startLive(String system, boolean half) {
        runOnUiThread(() -> {
            liveSystem = system;
            liveHalf = half;
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 8);
                return;
            }
            stopLive();
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            live = new Live(this, system, half);
            live.start();
        });
    }

    void stopLive() {
        Live l = live;
        live = null;
        if (l != null) l.stop();
        runOnUiThread(() -> {
            if (live == null) getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        });
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] names, int[] res) {
        super.onRequestPermissionsResult(code, names, res);
        if (code != 8 || liveSystem == null) return;
        if (res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED) startLive(liveSystem, liveHalf);
        else live("error", "mic");
    }

    void listen() {
        runOnUiThread(() -> {
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag());
            i.putExtra(RecognizerIntent.EXTRA_PROMPT, "Te escucho…");
            try {
                startActivityForResult(i, VOICE);
            } catch (Exception e) {
                js("window.__voice&&__voice(null)");
            }
        });
    }

    void speak(final String text) {
        runOnUiThread(() -> {
            if (tts != null) tts.stop();
            if (text.isEmpty()) {
                pendingSpeech = "";
                return;
            }
            pendingSpeech = text;
            if (tts == null) {
                tts = new TextToSpeech(this, st -> {
                    ttsReady = st == TextToSpeech.SUCCESS;
                    if (ttsReady) {
                        Locale l = Locale.getDefault();
                        tts.setLanguage("es".equals(l.getLanguage()) ? l : new Locale("es"));
                        say();
                    }
                });
            } else if (ttsReady) {
                say();
            }
        });
    }

    private void say() {
        String t = pendingSpeech;
        pendingSpeech = "";
        while (!t.isEmpty()) {
            int cut = Math.min(3000, t.length());
            if (cut < t.length()) {
                int dot = t.lastIndexOf('.', cut);
                if (dot > 500) cut = dot + 1;
            }
            tts.speak(t.substring(0, cut), TextToSpeech.QUEUE_ADD, null, "k" + t.length());
            t = t.substring(cut);
        }
    }

    void printHtml(final String title, final String html) {
        runOnUiThread(() -> {
            printer = new WebView(this);
            printer.getSettings().setJavaScriptEnabled(false);
            printer.setWebViewClient(new Local() {
                private boolean sent;

                @Override
                public void onPageFinished(WebView v, String url) {
                    if (sent) return;
                    sent = true;
                    v.postDelayed(() -> {
                        PrintManager pm = (PrintManager) getSystemService(PRINT_SERVICE);
                        if (pm == null) return;
                        try {
                            pm.print(title, v.createPrintDocumentAdapter(title), new PrintAttributes.Builder()
                                    .setMediaSize(PrintAttributes.MediaSize.NA_LETTER)
                                    .setColorMode(PrintAttributes.COLOR_MODE_COLOR).build());
                        } catch (Exception e) {
                            js("window.toast&&toast('No se pudo abrir el PDF')");
                        }
                    }, 400);
                }
            });
            printer.loadDataWithBaseURL("https://" + HOST + "/doc", html, "text/html", "UTF-8", null);
        });
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == PICK && fileCallback != null) {
            ArrayList<Uri> out = new ArrayList<>();
            if (res == RESULT_OK && data != null) {
                ClipData c = data.getClipData();
                if (c != null) for (int i = 0; i < c.getItemCount(); i++) out.add(c.getItemAt(i).getUri());
                else if (data.getData() != null) out.add(data.getData());
            }
            fileCallback.onReceiveValue(out.isEmpty() ? null : out.toArray(new Uri[0]));
            fileCallback = null;
        } else if (req == VOICE && res == RESULT_OK && data != null) {
            ArrayList<String> r = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            if (r != null && !r.isEmpty()) js("window.__voice&&__voice(" + JSONObject.quote(r.get(0)) + ")");
        }
    }

    @Override
    public void onBackPressed() {
        web.evaluateJavascript("(window.goBack&&window.goBack())?'si':'no'", v -> {
            if (v == null || !v.contains("si")) moveTaskToBack(true);
        });
    }

    @Override
    protected void onDestroy() {
        stopLive();
        if (tts != null) tts.shutdown();
        super.onDestroy();
    }

    void setBars(final String hex, final boolean dark) {
        runOnUiThread(() -> {
            try {
                Window w = getWindow();
                w.setStatusBarColor(Color.parseColor(hex));
                View d = w.getDecorView();
                int f = d.getSystemUiVisibility();
                if (dark) f &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                else f |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                d.setSystemUiVisibility(f);
            } catch (Exception ignored) { }
        });
    }
}
