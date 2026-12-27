package com.ale.kuntur;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.media.audiofx.AcousticEchoCanceler;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okio.ByteString;

/** Conversación por voz en vivo con Gemini Live: micrófono a 16 kHz, voz de vuelta a 24 kHz. */
final class Live {
    private static final String URL = "https://generativelanguage.googleapis.com/ws/"
            + "google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent";
    private static final String[] MODELS = {"gemini-3.8-live", "gemini-4-live", "gemini-live-1",
            "gemini-2.5-flash-native-audio-preview-12-2025"};

    private final MainActivity act;
    private final String system;
    private final boolean half;
    private final String tools;
    private final OkHttpClient http = new OkHttpClient.Builder().pingInterval(20, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.SECONDS).build();
    private final LinkedBlockingQueue<byte[]> voice = new LinkedBlockingQueue<>();
    private volatile WebSocket ws;
    private volatile boolean on = true;
    private volatile boolean ready;
    private volatile boolean everReady;
    private volatile boolean mute;
    private volatile boolean playing;
    private volatile boolean flush;
    private volatile String handle = "";
    private int attempt;
    private int retries;

    Live(MainActivity act, String system, boolean half, String tools) {
        this.act = act;
        this.system = system;
        this.half = half;
        this.tools = tools;
    }

    void start() {
        new Thread(this::mic, "mic").start();
        new Thread(this::speaker, "voz").start();
        connect();
    }

    void stop() {
        on = false;
        WebSocket w = ws;
        if (w != null) w.close(1000, null);
        http.dispatcher().executorService().shutdown();
    }

    void setMute(boolean m) {
        mute = m;
        if (m) send(obj("realtimeInput", obj("audioStreamEnd", true)));
    }

    void text(String t) {
        send(obj("realtimeInput", obj("text", t)));
    }

    void image(String b64) {
        send(obj("realtimeInput", obj("video", put(obj("data", b64), "mimeType", "image/jpeg"))));
    }

    void tool(String id, String name, String result) {
        JSONObject f = obj("name", name);
        put(f, "id", id);
        put(f, "response", obj("result", result));
        send(obj("toolResponse", obj("functionResponses", new JSONArray().put(f))));
    }

    private static JSONObject put(JSONObject o, String k, Object v) {
        try {
            o.put(k, v);
        } catch (Exception ignored) { }
        return o;
    }

    private static JSONObject obj(String k, Object v) {
        return put(new JSONObject(), k, v);
    }

    private void send(JSONObject o) {
        WebSocket w = ws;
        if (w != null && ready) w.send(o.toString());
    }

    /** Prueba cada modelo gratis con las dos formas que acepta Google para pedir voz. */
    private void connect() {
        if (!on) return;
        ready = false;
        final int mine = attempt;
        Request r = new Request.Builder().url(URL).header("x-goog-api-key", Keys.get(act, "gemini")).build();
        ws = http.newWebSocket(r, new WebSocketListener() {
            private boolean over;

            @Override
            public void onOpen(WebSocket w, Response res) {
                JSONArray audio = new JSONArray().put("AUDIO");
                JSONObject s = obj("model", "models/" + MODELS[mine / 2]);
                if (mine % 2 == 0) put(s, "responseModalities", audio);
                else put(s, "generationConfig", obj("responseModalities", audio));
                put(s, "systemInstruction", obj("parts", new JSONArray().put(obj("text", system))));
                Object t = obj("googleSearch", new JSONObject());
                if (!tools.isEmpty()) try {
                    t = obj("functionDeclarations", new JSONArray(tools));
                } catch (Exception ignored) { }
                put(s, "tools", new JSONArray().put(t));
                put(s, "inputAudioTranscription", new JSONObject());
                put(s, "outputAudioTranscription", new JSONObject());
                put(s, "contextWindowCompression", obj("slidingWindow", new JSONObject()));
                put(s, "sessionResumption", handle.isEmpty() ? new JSONObject() : obj("handle", handle));
                w.send(obj("setup", s).toString());
            }

            @Override
            public void onMessage(WebSocket w, String t) {
                if (w == ws) got(t);
            }

            @Override
            public void onMessage(WebSocket w, ByteString b) {
                if (w == ws) got(b.utf8());
            }

            @Override
            public void onClosing(WebSocket w, int code, String why) {
                w.close(1000, null);
                end(w, code, why);
            }

            @Override
            public void onFailure(WebSocket w, Throwable e, Response res) {
                end(w, res == null ? 0 : res.code(), String.valueOf(e.getMessage()));
            }

            private void end(WebSocket w, int code, String why) {
                if (over || w != ws) return;
                over = true;
                lost(code, why);
            }
        });
    }

    private void lost(int code, String why) {
        ready = false;
        if (!on) return;
        String y = why.toLowerCase();
        if (code == 400 || code == 401 || code == 403 || y.contains("api key")) {
            act.live("error", "key");
        } else if (everReady) {
            if (y.contains("quota") || y.contains("exceeded")) act.live("error", "quota");
            else if (retries++ < 4) {
                act.live("again", "");
                later(retries * 700);
            } else act.live("error", "net");
        } else if (code == 0) {
            if (retries++ < 2) later(900);
            else act.live("error", "net");
        } else if (++attempt < MODELS.length * 2) {
            connect();
        } else {
            act.live("error", y.contains("quota") || y.contains("exceeded") || code == 429 ? "quota" : code + " " + why);
        }
    }

    private void later(int ms) {
        new Thread(() -> {
            try {
                Thread.sleep(ms);
            } catch (InterruptedException ignored) { }
            connect();
        }).start();
    }

    private void got(String t) {
        try {
            JSONObject m = new JSONObject(t);
            if (m.has("setupComplete")) {
                ready = true;
                everReady = true;
                retries = 0;
                act.live("ready", "");
            }
            JSONObject h = m.optJSONObject("sessionResumptionUpdate");
            if (h != null && h.optBoolean("resumable", true) && !h.optString("newHandle").isEmpty())
                handle = h.optString("newHandle");
            JSONObject c = m.optJSONObject("serverContent");
            if (c != null) {
                if (c.optBoolean("interrupted")) {
                    voice.clear();
                    flush = true;
                    act.live("turn", "");
                }
                JSONObject a = c.optJSONObject("inputTranscription");
                if (a != null) act.live("you", a.optString("text"));
                a = c.optJSONObject("outputTranscription");
                if (a != null) act.live("bot", a.optString("text"));
                a = c.optJSONObject("modelTurn");
                JSONArray p = a == null ? null : a.optJSONArray("parts");
                for (int i = 0; p != null && i < p.length(); i++) {
                    JSONObject d = p.getJSONObject(i).optJSONObject("inlineData");
                    if (d != null) voice.add(Base64.decode(d.getString("data"), Base64.DEFAULT));
                }
                if (c.optBoolean("turnComplete")) act.live("turn", "");
            }
            JSONObject tc = m.optJSONObject("toolCall");
            if (tc != null) act.live("tool", tc.toString());
            if (m.has("goAway") && !handle.isEmpty()) {
                WebSocket old = ws;
                connect();
                old.close(1000, null);
            }
        } catch (Exception ignored) { }
    }

    private void mic() {
        AudioRecord rec = null;
        AcousticEchoCanceler echo = null;
        try {
            int min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            rec = new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, 16000, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, Math.max(min, 6400));
            if (rec.getState() != AudioRecord.STATE_INITIALIZED) throw new Exception();
            if (AcousticEchoCanceler.isAvailable()) {
                echo = AcousticEchoCanceler.create(rec.getAudioSessionId());
                if (echo != null) echo.setEnabled(true);
            }
            rec.startRecording();
            byte[] b = new byte[3200];
            while (on) {
                int n = rec.read(b, 0, b.length);
                if (n < 0) throw new Exception();
                if (n == 0 || mute || !ready || (half && playing)) continue;
                send(obj("realtimeInput", obj("audio", put(obj("data", Base64.encodeToString(b, 0, n, Base64.NO_WRAP)),
                        "mimeType", "audio/pcm;rate=16000"))));
            }
        } catch (Exception e) {
            if (on) act.live("error", "mic");
        } finally {
            if (echo != null) echo.release();
            if (rec != null) rec.release();
        }
    }

    private void speaker() {
        AudioTrack out = null;
        try {
            int min = AudioTrack.getMinBufferSize(24000, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
            out = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(24000).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setBufferSizeInBytes(Math.max(min, 9600)).build();
            out.play();
            while (on) {
                byte[] b = voice.poll(350, TimeUnit.MILLISECONDS);
                if (flush) {
                    flush = false;
                    out.pause();
                    out.flush();
                    out.play();
                }
                if (b == null) {
                    if (playing) {
                        playing = false;
                        act.live("listening", "");
                    }
                    continue;
                }
                if (!playing) {
                    playing = true;
                    act.live("speaking", "");
                }
                for (int i = 0; i < b.length && on && !flush; i += 4800) out.write(b, i, Math.min(4800, b.length - i));
            }
        } catch (Exception ignored) {
        } finally {
            if (out != null) out.release();
        }
    }
}
