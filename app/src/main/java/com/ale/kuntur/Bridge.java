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
    public void liveStart(boolean offline) {
        act.startLive(offline);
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
    public void liveHold(boolean h) {
        Live l = act.live;
        if (l != null) l.setHold(h);
    }

    /** Dice una frase; las siguientes se encolan. Al terminar todas avisa con __live('spoken'). */
    @JavascriptInterface
    public void speakAdd(String text, boolean first) {
        act.speakAdd(text, first);
    }

    @JavascriptInterface
    public void httpRaw(String id, String url, String type, String data) {
        act.net.form(id, url, data);
    }

    @JavascriptInterface
    public String localState() {
        return Local.state(act);
    }

    @JavascriptInterface
    public int ram() {
        return Local.ram(act);
    }

    @JavascriptInterface
    public void localDownload() {
        Local.download(act);
    }

    @JavascriptInterface
    public void localDelete() {
        Local.delete(act);
    }

    @JavascriptInterface
    public void localAsk(String id, String system, String history, String text, String image) {
        Local.ask(act, id, system, history, text, image);
    }

    @JavascriptInterface
    public void localStop() {
        Local.stop();
    }

    /** Abre otra app para que la persona termine la acción allá. */
    @JavascriptInterface
    public void openIn(String what, String text, String detail, double from, double to) {
        final Intent i;
        if (what.equals("calendario")) {
            i = new Intent(Intent.ACTION_INSERT).setData(android.provider.CalendarContract.Events.CONTENT_URI)
                    .putExtra("title", text).putExtra("description", detail);
            if (from > 0) i.putExtra("beginTime", (long) from).putExtra("endTime", (long) (to > from ? to : from + 3600000));
        } else if (what.equals("mapa")) {
            i = new Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(text)));
        } else if (what.equals("web") && text.startsWith("https://")) {
            i = new Intent(Intent.ACTION_VIEW, Uri.parse(text));
        } else {
            shareText(text);
            return;
        }
        act.runOnUiThread(() -> {
            try {
                act.startActivity(i);
            } catch (Exception ignored) { }
        });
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
        act.hush();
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
