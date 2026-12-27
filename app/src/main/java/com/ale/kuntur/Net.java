package com.ale.kuntur;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Habla con Claude y con Gemini. También busca fotos libres. No puede conectarse a ningún otro sitio. */
final class Net {
    private static final String CLAUDE = "api.anthropic.com";
    private static final String GEMINI = "generativelanguage.googleapis.com";
    /** Bancos de fotos libres: no llevan llave. */
    private static final String PHOTOS = "commons.wikimedia.org upload.wikimedia.org api.openverse.org";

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

    void start(String id, String method, String url, String body, boolean stream) {
        pool.execute(() -> run(id, method, url, body, stream));
    }

    private void run(String id, String method, String url, String body, boolean stream) {
        HttpURLConnection c = null;
        try {
            URL u = new URL(url);
            boolean claude = CLAUDE.equals(u.getHost());
            boolean gemini = GEMINI.equals(u.getHost());
            boolean photos = Arrays.asList(PHOTOS.split(" ")).contains(u.getHost());
            if (!"https".equals(u.getProtocol()) || !(claude || gemini || photos))
                throw new Exception("Dirección no permitida");
            c = (HttpURLConnection) u.openConnection();
            live.put(id, c);
            c.setRequestMethod(method);
            c.setConnectTimeout(30000);
            c.setReadTimeout(600000);
            c.setRequestProperty("Content-Type", "application/json");
            if (claude) {
                c.setRequestProperty("x-api-key", Keys.get(act, "claude"));
                c.setRequestProperty("anthropic-version", "2023-06-01");
            } else if (gemini) {
                c.setRequestProperty("x-goog-api-key", Keys.get(act, "gemini"));
            } else {
                c.setRequestProperty("User-Agent", "KunturApp/1.0 (app personal Android; https://github.com/aLEhua-dot/LUNITA)");
            }
            if (!body.isEmpty()) {
                byte[] b = body.getBytes(StandardCharsets.UTF_8);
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
