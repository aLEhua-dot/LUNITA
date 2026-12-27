package com.ale.kuntur;

import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Habla con Cloudflare, Groq y GitHub. También busca fotos libres. No puede conectarse a ningún otro sitio. */
final class Net {
    private static final String CF = "api.cloudflare.com";
    private static final String GROQ = "api.groq.com";
    private static final String GITHUB = "api.github.com";
    /** Bancos de fotos libres: no llevan llave. */
    private static final String PHOTOS = "commons.wikimedia.org upload.wikimedia.org api.openverse.org es.wikipedia.org en.wikipedia.org";

    private final MainActivity act;
    private final ExecutorService pool = Executors.newCachedThreadPool();
    private final Map<String, HttpURLConnection> live = new ConcurrentHashMap<>();
    private final Map<String, Boolean> stopped = new ConcurrentHashMap<>();

    Net(MainActivity act) {
        this.act = act;
    }

    void cancel(String id) {
        stopped.put(id, true);
        final HttpURLConnection c = live.remove(id);
        if (c != null) pool.execute(c::disconnect);
    }

    /** Envía un formulario con archivos: {fields:{}, files:[{k,n,t,d}]}. */
    void form(String id, String url, String json) {
        pool.execute(() -> {
            try {
                String b = "kuntur" + Long.toHexString(System.nanoTime());
                JSONObject o = new JSONObject(json);
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                JSONObject f = o.getJSONObject("fields");
                for (Iterator<String> it = f.keys(); it.hasNext(); ) {
                    String k = it.next();
                    out.write(("--" + b + "\r\nContent-Disposition: form-data; name=\"" + k + "\"\r\n\r\n"
                            + f.getString(k) + "\r\n").getBytes(StandardCharsets.UTF_8));
                }
                JSONArray a = o.getJSONArray("files");
                for (int i = 0; i < a.length(); i++) {
                    JSONObject x = a.getJSONObject(i);
                    out.write(("--" + b + "\r\nContent-Disposition: form-data; name=\"" + x.getString("k") + "\"; filename=\""
                            + x.getString("n") + "\"\r\nContent-Type: " + x.getString("t") + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
                    out.write(Base64.decode(x.getString("d"), Base64.DEFAULT));
                    out.write("\r\n".getBytes(StandardCharsets.UTF_8));
                }
                out.write(("--" + b + "--\r\n").getBytes(StandardCharsets.UTF_8));
                run(id, "POST", url, out.toByteArray(), "multipart/form-data; boundary=" + b, false);
            } catch (Exception e) {
                act.net(id, "error", String.valueOf(e.getMessage()));
            }
        });
    }

    void start(String id, String method, String url, String body, boolean stream) {
        pool.execute(() -> run(id, method, url, body.getBytes(StandardCharsets.UTF_8), "application/json", stream));
    }

    private void run(String id, String method, String url, byte[] body, String type, boolean stream) {
        HttpURLConnection c = null;
        try {
            URL u = new URL(url);
            String who = CF.equals(u.getHost()) ? "cloudflare" : GROQ.equals(u.getHost()) ? "groq"
                    : GITHUB.equals(u.getHost()) ? "github" : "";
            boolean photos = Arrays.asList(PHOTOS.split(" ")).contains(u.getHost());
            if (!"https".equals(u.getProtocol()) || (who.isEmpty() && !photos))
                throw new Exception("Dirección no permitida");
            c = (HttpURLConnection) u.openConnection();
            live.put(id, c);
            if (method.equals("PATCH")) { // Android no siempre deja usar PATCH directo
                c.setRequestMethod("POST");
                c.setRequestProperty("X-HTTP-Method-Override", "PATCH");
            } else c.setRequestMethod(method);
            c.setConnectTimeout(30000);
            c.setReadTimeout(600000);
            c.setRequestProperty("Content-Type", type);
            if (!who.isEmpty()) {
                c.setRequestProperty("Authorization", "Bearer " + Keys.get(act, who));
                if (who.equals("github")) c.setRequestProperty("Accept", u.getPath().contains("/releases/assets/")
                        ? "application/octet-stream" : "application/vnd.github+json");
            }
            if (!who.equals("groq") && !who.equals("cloudflare")) {
                c.setRequestProperty("User-Agent", "KunturApp/1.0 (app personal Android; https://github.com/aLEhua-dot/LUNITA)");
            }
            if (body.length > 0) {
                byte[] b = body;
                c.setDoOutput(true);
                c.setFixedLengthStreamingMode(b.length);
                try (OutputStream o = c.getOutputStream()) {
                    o.write(b);
                }
            }
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            if (stream && code < 400) {
                StringBuilder buf = new StringBuilder();
                long last = 0;
                try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = r.readLine()) != null) {
                        if (!line.startsWith("data:")) continue;
                        buf.append(line.substring(5).trim()).append('\n');
                        long now = System.currentTimeMillis();
                        if (now - last > 70 || !r.ready()) {
                            act.net(id, "chunk", buf.toString());
                            buf.setLength(0);
                            last = now;
                        }
                    }
                }
                if (buf.length() > 0) act.net(id, "chunk", buf.toString());
            } else {
                File f = new File(act.getCacheDir(), "r-" + id);
                try (FileOutputStream o = new FileOutputStream(f)) {
                    if (in != null) {
                        byte[] b = new byte[65536];
                        int n;
                        while ((n = in.read(b)) > 0) o.write(b, 0, n);
                    }
                }
            }
            act.net(id, "done", String.valueOf(code));
        } catch (Exception e) {
            act.net(id, stopped.containsKey(id) ? "stopped" : "error", String.valueOf(e.getMessage()));
        } finally {
            live.remove(id);
            stopped.remove(id);
            if (c != null) c.disconnect();
        }
    }
}
