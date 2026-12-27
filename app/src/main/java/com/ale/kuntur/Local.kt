package com.ale.kuntur

import android.app.ActivityManager
import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.util.Base64
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.MessageCallback
import com.google.ai.edge.litertlm.SamplerConfig
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

/** El cerebro que vive en el celular: Gemma 4 E2B. Funciona sin internet y nada sale del aparato. */
object Local {
    private const val URL =
        "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm"
    private const val NAME = "gemma-4-E2B-it.litertlm"
    private val worker = Executors.newSingleThreadExecutor()
    private var engine: Engine? = null
    private var sees = false

    @Volatile
    private var talk: Conversation? = null

    @Volatile
    private var stopped = false

    private fun file(c: Context) = File(c.getExternalFilesDir(null), NAME)
    private fun prefs(c: Context) = c.getSharedPreferences("kuntur_local", Context.MODE_PRIVATE)

    @JvmStatic
    fun ram(c: Context): Int {
        val m = ActivityManager.MemoryInfo()
        (c.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(m)
        return Math.round(m.totalMem / 1073741824.0 + 0.4).toInt()
    }

    /** "ready", "none", "failed" o el porcentaje descargado. */
    @JvmStatic
    fun state(c: Context): String {
        val p = prefs(c)
        if (p.getBoolean("ok", false) && file(c).exists()) return "ready"
        val id = p.getLong("id", -1)
        if (id < 0) return "none"
        val dm = c.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        dm.query(DownloadManager.Query().setFilterById(id))?.use { q ->
            if (!q.moveToFirst()) return "none"
            val st = q.getInt(q.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            val done = q.getLong(q.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
            val all = q.getLong(q.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
            if (st == DownloadManager.STATUS_SUCCESSFUL) {
                if (file(c).length() < 1_000_000_000L) return "failed"
                p.edit().putBoolean("ok", true).apply()
                return "ready"
            }
            if (st == DownloadManager.STATUS_FAILED) return "failed"
            return if (all > 0) (done * 100 / all).toString() else "0"
        }
        return "none"
    }

    @JvmStatic
    fun download(c: Context) {
        if (state(c) == "ready" || state(c).toIntOrNull() != null) return
        file(c).delete()
        val r = DownloadManager.Request(Uri.parse(URL)).setTitle("Cerebro sin internet de Kuntur")
            .setAllowedOverMetered(false)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
            .setDestinationInExternalFilesDir(c, null, NAME)
        val id = (c.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(r)
        prefs(c).edit().putLong("id", id).putBoolean("ok", false).apply()
    }

    @JvmStatic
    fun delete(c: Context) {
        worker.execute {
            close()
            file(c).delete()
        }
        prefs(c).edit().clear().apply()
    }

    private fun close() {
        try {
            talk?.close()
            engine?.close()
        } catch (_: Throwable) {
        }
        talk = null
        engine = null
    }

    private fun load(c: Context): Engine {
        engine?.let { return it }
        val path = file(c).absolutePath
        val cache = c.cacheDir.absolutePath
        val tries = listOf(
            { EngineConfig(modelPath = path, backend = Backend.GPU(), visionBackend = Backend.GPU(), maxNumTokens = 4096, cacheDir = cache) } to true,
            { EngineConfig(modelPath = path, backend = Backend.CPU(), visionBackend = Backend.GPU(), maxNumTokens = 4096, cacheDir = cache) } to true,
            { EngineConfig(modelPath = path, backend = Backend.CPU(), maxNumTokens = 4096, cacheDir = cache) } to false
        )
        var last: Throwable? = null
        for ((cfg, eyes) in tries) {
            try {
                val e = Engine(cfg())
                e.initialize()
                engine = e
                sees = eyes
                return e
            } catch (t: Throwable) {
                last = t
            }
        }
        throw last ?: IllegalStateException("No se pudo abrir")
    }

    private fun line(text: String, end: Boolean): String {
        val c = JSONObject().put("delta", JSONObject().put("content", text))
        if (end) c.put("finish_reason", "stop")
        return JSONObject().put("choices", JSONArray().put(c)).toString() + "\n"
    }

    @JvmStatic
    fun ask(act: MainActivity, id: String, system: String, history: String, text: String, image: String) {
        stopped = false
        worker.execute {
            try {
                val e = load(act)
                val h = JSONArray(history)
                val past = ArrayList<Message>()
                for (i in 0 until h.length()) {
                    val m = h.getJSONArray(i)
                    past.add(if (m.getString(0) == "user") Message.user(m.getString(1)) else Message.model(m.getString(1)))
                }
                val conv = e.createConversation(
                    ConversationConfig(
                        systemInstruction = Contents.of(system),
                        initialMessages = past,
                        samplerConfig = SamplerConfig(topK = 40, topP = 0.95, temperature = 0.6)
                    )
                )
                talk = conv
                val wait = CountDownLatch(1)
                var bad: Throwable? = null
                val msg = if (image.isNotEmpty() && sees)
                    Contents.of(Content.ImageBytes(Base64.decode(image, Base64.DEFAULT)), Content.Text(text))
                else Contents.of(if (image.isNotEmpty()) "$text\n(Hay una foto que este celular no puede ver sin internet; avísalo.)" else text)
                conv.sendMessageAsync(msg, object : MessageCallback {
                    override fun onMessage(message: Message) {
                        if (!stopped) act.net(id, "chunk", line(message.toString(), false))
                    }

                    override fun onDone() {
                        wait.countDown()
                    }

                    override fun onError(throwable: Throwable) {
                        bad = throwable
                        wait.countDown()
                    }
                })
                wait.await()
                talk = null
                conv.close()
                if (stopped) act.net(id, "stopped", "")
                else if (bad != null) throw bad!!
                else {
                    act.net(id, "chunk", line("", true))
                    act.net(id, "done", "200")
                }
            } catch (t: Throwable) {
                close()
                act.net(id, if (stopped) "stopped" else "local", (t.message ?: "").take(160))
            }
        }
    }

    @JvmStatic
    fun stop() {
        stopped = true
        try {
            talk?.cancelProcess()
        } catch (_: Throwable) {
        }
    }
}
