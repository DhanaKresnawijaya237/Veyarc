package com.veyarc.feature.assistant

import android.content.Context
import com.veyarc.data.storage.AssistantProviderCatalog
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Downloads reviewed metadata only. Credentials, chats and workflows never enter this client. */
object AssistantCatalogUpdater {
    enum class Outcome { UPDATED, CHECKED, UNAVAILABLE, SKIPPED }
    private const val URL = "https://raw.githubusercontent.com/DhanaKresnawijaya237/Veyarc/main/apps/android/data/src/main/resources/assistant-providers.json"
    private const val MAX_BYTES = 4 * 1024 * 1024
    private val running = AtomicBoolean(false)
    private val http by lazy {
        OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).connectTimeout(10, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS)
            .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).cookieJar(CookieJar.NO_COOKIES).build()
    }

    /** Call off the UI thread. Failed automatic attempts wait an hour; successful ones a day. */
    fun refresh(context: Context, force: Boolean = false): Outcome {
        if (!running.compareAndSet(false, true)) return Outcome.SKIPPED
        try {
            val prefs = context.getSharedPreferences("assistant-catalog-refresh", Context.MODE_PRIVATE)
            val now = System.currentTimeMillis()
            val due = prefs.getLong("next-check", 0)
            if (!force && due > now && due - now <= TimeUnit.DAYS.toMillis(1)) return Outcome.SKIPPED
            prefs.edit().putLong("next-check", now + TimeUnit.HOURS.toMillis(1)).apply()
            return runCatching {
                val bytes = http.newCall(Request.Builder().url(URL).header("Accept", "application/json, text/plain").header("Accept-Encoding", "identity").build()).execute().use { response ->
                    check(response.code == 200 && response.body.contentLength() <= MAX_BYTES)
                    response.body.byteStream().use { input ->
                        val bytes = ByteArray(MAX_BYTES + 1)
                        var count = 0
                        while (count < bytes.size) {
                            val read = input.read(bytes, count, bytes.size - count)
                            if (read < 0) break
                            count += read
                        }
                        require(count <= MAX_BYTES)
                        bytes.copyOf(count)
                    }
                }
                val changed = AssistantProviderCatalog.saveDirectory(context, bytes)
                prefs.edit().putLong("next-check", now + TimeUnit.DAYS.toMillis(1)).apply()
                if (changed) Outcome.UPDATED else Outcome.CHECKED
            }.getOrDefault(Outcome.UNAVAILABLE)
        } catch (_: Exception) {
            return Outcome.UNAVAILABLE
        } finally {
            running.set(false)
        }
    }
}
