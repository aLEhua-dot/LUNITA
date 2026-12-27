package com.ale.kuntur;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.StrictMode;
import android.provider.MediaStore;
import android.util.Base64;
import android.webkit.JavascriptInterface;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.ArrayList;

/** Lo que la página puede pedirle al celular: guardar, compartir, copiar, colores y avisos. */
public class Bridge {

    private final MainActivity act;

    Bridge(MainActivity act) {
        this.act = act;
    }

    /** Guarda un archivo en Descargas/Kuntur. Devuelve "ok" o "error". */
    @JavascriptInterface
    public String saveFile(String name, String base64, String mime) {
        try {
            Uri uri = write(name, Base64.decode(base64, Base64.DEFAULT), mime);
            return uri != null ? "ok" : "error";
        } catch (Exception e) {
            return "error";
        }
    }

    /** Guarda el archivo y abre el menú para mandarlo (WhatsApp, correo...). */
    @JavascriptInterface
    public void shareFile(String name, String base64, String mime) {
        try {
            final Uri uri = write(name, Base64.decode(base64, Base64.DEFAULT), mime);
            if (uri == null) return;
            final Intent send = new Intent(Intent.ACTION_SEND);
            send.setType(mime);
            send.putExtra(Intent.EXTRA_STREAM, uri);
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            act.runOnUiThread(() -> act.startActivity(Intent.createChooser(send, "Enviar con…")));
        } catch (Exception ignored) { }
    }

    @JavascriptInterface
    public void shareText(String text) {
        final Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_TEXT, text);
        act.runOnUiThread(() -> act.startActivity(Intent.createChooser(send, "Enviar con…")));
    }

    @JavascriptInterface
    public void copyText(String text) {
        act.runOnUiThread(() -> {
            ClipboardManager cm = (ClipboardManager) act.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("Kuntur", text));
        });
    }

    @JavascriptInterface
    public void setBarColor(String hex, boolean dark) {
        act.setBars(hex, dark);
    }

    /** Recibe la lista de avisos [{at, title, text}] y los programa. */
    @JavascriptInterface
    public void setReminders(String json) {
        Reminders.save(act, json);
        Reminders.schedule(act);
    }

    /** Pide algo a internet. La respuesta vuelve por window.__net(id, tipo, dato). */
    @JavascriptInterface
    public void http(String id, String method, String url, String body, boolean stream) {
        act.net.start(id, method, url, body, stream);
    }

    @JavascriptInterface
    public void cancel(String id) {
        act.net.cancel(id);
    }

    @JavascriptInterface
    public void forget(String id) {
        if (id.matches("[a-z0-9]+")) new File(act.getCacheDir(), "r-" + id).delete();
    }

    @JavascriptInterface
    public boolean setKey(String who, String key) {
        return Keys.set(act, who, key.trim());
    }

    @JavascriptInterface
    public boolean hasKey(String who) {
        return !Keys.get(act, who).isEmpty();
    }

    @JavascriptInterface
    public void liveStart(String system, boolean half, String tools) {
        act.startLive(system, half, tools);
    }

    @JavascriptInterface
    public void liveStop() {
        act.stopLive();
    }

    @JavascriptInterface
    public void liveMute(boolean m) {
        Live l = act.live;
        if (l != null) l.setMute(m);
    }

    @JavascriptInterface
    public void liveText(String t) {
        Live l = act.live;
        if (l != null) l.text(t);
    }

    @JavascriptInterface
    public void liveImage(String b64) {
        Live l = act.live;
        if (l != null) l.image(b64);
    }

    @JavascriptInterface
    public void liveTool(String id, String name, String result) {
        Live l = act.live;
        if (l != null) l.tool(id, name, result);
    }

    @JavascriptInterface
    public void ttsFile(String id, String text) {
        if (id.matches("[a-z0-9]+")) act.ttsFile(id, text);
    }

    @JavascriptInterface
    public String takeShared() {
        String s = act.shared;
        act.shared = "";
        return s;
    }

    @JavascriptInterface
    public void openArtifact(String id, String html) {
        ArtifactActivity.html = html;
        ArtifactActivity.id = id.replaceAll("[^a-z0-9]", "");
        act.runOnUiThread(() -> act.startActivity(new Intent(act, ArtifactActivity.class)));
    }

    /** Manda un texto con archivos [{name, mime, data}] a otra app, por ejemplo Claude. */
    @JavascriptInterface
    public void sendFiles(String pkg, String text, String json) {
        try {
            final ArrayList<Uri> uris = new ArrayList<>();
            org.json.JSONArray a = new org.json.JSONArray(json);
            for (int i = 0; i < a.length(); i++) {
                org.json.JSONObject o = a.getJSONObject(i);
                Uri u = write(o.getString("name"), Base64.decode(o.getString("data"), Base64.DEFAULT), o.getString("mime"));
                if (u != null) uris.add(u);
            }
            if (uris.isEmpty()) {
                sendTo(pkg, text);
                return;
            }
            copyText(text);
            final Intent send = new Intent(uris.size() > 1 ? Intent.ACTION_SEND_MULTIPLE : Intent.ACTION_SEND);
            send.setType(uris.size() > 1 ? "*/*" : a.getJSONObject(0).getString("mime"));
            if (uris.size() > 1) send.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
            else send.putExtra(Intent.EXTRA_STREAM, uris.get(0));
            send.putExtra(Intent.EXTRA_TEXT, text);
            ClipData clip = ClipData.newRawUri("", uris.get(0));
            for (int i = 1; i < uris.size(); i++) clip.addItem(new ClipData.Item(uris.get(i)));
            send.setClipData(clip);
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            act.runOnUiThread(() -> {
                try {
                    act.startActivity(new Intent(send).setPackage(pkg));
                } catch (Exception e) {
                    act.startActivity(Intent.createChooser(send, "Enviar a…"));
                }
            });
        } catch (Exception e) {
            sendTo(pkg, text);
        }
    }

    /** Pasa un texto a otra app instalada (Claude, Gemini). Si no está, ofrece elegir. */
    @JavascriptInterface
    public void sendTo(String pkg, String text) {
        copyText(text);
        final Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_TEXT, text);
        act.runOnUiThread(() -> {
            try {
                act.startActivity(new Intent(send).setPackage(pkg));
            } catch (Exception e) {
                act.startActivity(Intent.createChooser(send, "Enviar a…"));
            }
        });
    }

    @JavascriptInterface
    public void listen() {
        act.listen();
    }

    @JavascriptInterface
    public void speak(String text) {
        act.speak(text);
    }

    @JavascriptInterface
    public void hush() {
        act.speak("");
    }

    /** Abre la pantalla de imprimir de Android, donde se elige "Guardar como PDF". */
    @JavascriptInterface
    public void print(String title, String html) {
        act.printHtml(title, html);
    }

    @JavascriptInterface
    public String version() {
        return "1";
    }

    private Uri write(String name, byte[] data, String mime) throws Exception {
        if (Build.VERSION.SDK_INT >= 29) {
            ContentResolver cr = act.getContentResolver();
            ContentValues v = new ContentValues();
            v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
            v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
            v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Kuntur");
            Uri uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
            if (uri == null) return null;
            try (OutputStream out = cr.openOutputStream(uri)) {
                if (out == null) return null;
                out.write(data);
            }
            return uri;
        }
        // Android 9 o anterior: carpeta de la app, sin pedir permisos
        File dir = act.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        if (dir == null) dir = act.getFilesDir();
        if (!dir.exists()) dir.mkdirs();
        File f = new File(dir, name);
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(data);
        }
        StrictMode.setVmPolicy(new StrictMode.VmPolicy.Builder().build());
        return Uri.fromFile(f);
    }
}
