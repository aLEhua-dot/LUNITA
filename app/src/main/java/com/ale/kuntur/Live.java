package com.ale.kuntur;

import android.content.Intent;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Bundle;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.util.Base64;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayDeque;
import java.util.ArrayList;

/** Oído de la conversación en vivo: detecta cuándo la persona habla y entrega la frase completa. */
final class Live {
    private static final int RATE = 16000;
    private static final int FRAME = 640; // 20 ms

    private final MainActivity act;
    private final boolean offline;
    private volatile boolean on = true;
    private volatile boolean hold = true;
    private volatile boolean mute;
    private SpeechRecognizer ears;
    private int silent;

    Live(MainActivity act, boolean offline) {
        this.act = act;
        this.offline = offline;
    }

    void start() {
        if (offline) act.runOnUiThread(this::startEars);
        else new Thread(this::mic, "oido").start();
    }

    void stop() {
        on = false;
        act.runOnUiThread(() -> {
            if (ears != null) ears.destroy();
            ears = null;
        });
    }

    void setMute(boolean m) {
        mute = m;
        if (offline) act.runOnUiThread(this::hear);
    }

    void setHold(boolean h) {
        hold = h;
        if (offline) act.runOnUiThread(this::hear);
    }

    // ---- Sin internet: reconocimiento del propio celular
    private void startEars() {
        if (Build.VERSION.SDK_INT < 31 || !SpeechRecognizer.isOnDeviceRecognitionAvailable(act)) {
            act.live("error", "ears");
            return;
        }
        ears = SpeechRecognizer.createOnDeviceSpeechRecognizer(act);
        ears.setRecognitionListener(new RecognitionListener() {
            @Override public void onReadyForSpeech(Bundle b) { }
            @Override public void onBeginningOfSpeech() { act.live("voice", ""); }
            @Override public void onRmsChanged(float v) { }
            @Override public void onBufferReceived(byte[] b) { }
            @Override public void onEndOfSpeech() { }
            @Override public void onPartialResults(Bundle b) { }
            @Override public void onEvent(int t, Bundle b) { }

            @Override
            public void onError(int e) {
                if (e == 12 || e == 13) act.live("error", "ears");
                else again();
            }

            @Override
            public void onResults(Bundle b) {
                ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                String t = r == null || r.isEmpty() ? "" : r.get(0);
                if (t.trim().isEmpty()) again();
                else {
                    hold = true;
                    act.live("text", t);
                }
            }
        });
        act.live("ready", "");
    }

    private void again() {
        act.later(this::hear, 250);
    }

    private void hear() {
        if (ears == null || !on) return;
        ears.cancel();
        if (hold || mute) return;
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-ES");
        ears.startListening(i);
    }

    // ---- Con internet: graba solo la frase y la manda a transcribir
    private void mic() {
        AudioRecord rec = null;
        try {
            int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            rec = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, Math.max(min, FRAME * 20));
            if (rec.getState() != AudioRecord.STATE_INITIALIZED) throw new Exception();
            rec.startRecording();
            act.live("ready", "");
            ArrayDeque<byte[]> before = new ArrayDeque<>();
            ByteArrayOutputStream said = null;
            double floor = 200;
            int loud = 0;
            int voiced = 0;
            while (on) {
                byte[] b = new byte[FRAME];
                int n = 0;
                while (n < FRAME && on) {
                    int k = rec.read(b, n, FRAME - n);
                    if (k < 0) throw new Exception();
                    n += k;
                }
                if (hold || mute) {
                    said = null;
                    before.clear();
                    loud = 0;
                    continue;
                }
                double s = 0;
                for (int i = 0; i + 1 < FRAME; i += 2) {
                    int v = (short) ((b[i] & 255) | b[i + 1] << 8);
                    s += (double) v * v;
                }
                double rms = Math.sqrt(s / (FRAME / 2.0));
                boolean voice = rms > Math.max(floor * 2.8, 420);
                if (!voice) floor = Math.min(2500, floor * 0.96 + rms * 0.04);
                if (said == null) {
                    before.add(b);
                    if (before.size() > 20) before.poll();
                    loud = voice ? loud + 1 : Math.max(0, loud - 1);
                    if (loud >= 5) {
                        said = new ByteArrayOutputStream();
                        for (byte[] x : before) said.write(x);
                        before.clear();
                        loud = 0;
                        silent = 0;
                        voiced = 5;
                        act.live("voice", "");
                    }
                } else {
                    said.write(b);
                    if (voice) {
                        voiced++;
                        silent = 0;
                    } else silent++;
                    if (silent > 50 || said.size() > RATE * 2 * 45) {
                        byte[] pcm = said.toByteArray();
                        said = null;
                        if (voiced > 12) {
                            hold = true;
                            act.live("heard", Base64.encodeToString(wav(pcm), Base64.NO_WRAP));
                        }
                    }
                }
            }
        } catch (Exception e) {
            if (on) act.live("error", "mic");
        } finally {
            if (rec != null) rec.release();
        }
    }

    private static byte[] wav(byte[] pcm) {
        ByteBuffer h = ByteBuffer.allocate(44 + pcm.length).order(ByteOrder.LITTLE_ENDIAN);
        h.put("RIFF".getBytes()).putInt(36 + pcm.length).put("WAVEfmt ".getBytes()).putInt(16)
                .putShort((short) 1).putShort((short) 1).putInt(RATE).putInt(RATE * 2)
                .putShort((short) 2).putShort((short) 16).put("data".getBytes()).putInt(pcm.length).put(pcm);
        return h.array();
    }
}
