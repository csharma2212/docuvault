package com.docuvault.app.data.remote

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

/**
 * Optional online filename judge. Only runs if the user explicitly configures an
 * endpoint URL in preferences; otherwise returns null so DocuVault stays 100% offline.
 */
object OnlineNamingJudge {

    private const val PREFS_NAME = "docuvault_online_prefs"
    private const val KEY_ENDPOINT = "online_judge_endpoint"

    fun setEndpoint(context: Context, endpointUrl: String?) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (endpointUrl.isNullOrBlank()) {
            prefs.edit().remove(KEY_ENDPOINT).apply()
        } else {
            prefs.edit().putString(KEY_ENDPOINT, endpointUrl.trim()).apply()
        }
    }

    fun getEndpoint(context: Context): String? {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_ENDPOINT, null)
            ?.takeIf { it.isNotBlank() }
    }

    suspend fun suggestFilename(
        context: Context,
        extractedText: String,
        localCandidate: String
    ): String? = withContext(Dispatchers.IO) {
        val endpoint = getEndpoint(context) ?: return@withContext null
        return@withContext try {
            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 4000
                readTimeout = 4000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
            val payload = JSONObject().apply {
                put("text", extractedText.take(2000))
                put("local_candidate", localCandidate)
            }
            OutputStreamWriter(conn.outputStream).use { it.write(payload.toString()) }
            if (conn.responseCode in 200..299) {
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                JSONObject(body).optString("suggested_name").takeIf { it.isNotBlank() }
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }
}
