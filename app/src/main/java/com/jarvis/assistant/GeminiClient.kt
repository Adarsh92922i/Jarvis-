package com.jarvis.assistant

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

fun callGemini(ctx: Context, history: List<Pair<String, String>>, text: String): JSONObject {
    val key = ctx.getSharedPreferences("j", 0).getString("key", "") ?: ""
    val contents = JSONArray()
    history.takeLast(8).forEach {
        contents.put(JSONObject()
            .put("role", if (it.first == "user") "user" else "model")
            .put("parts", JSONArray().put(JSONObject().put("text", it.second))))
    }
    contents.put(JSONObject().put("role", "user")
        .put("parts", JSONArray().put(JSONObject().put("text", text))))
    val body = JSONObject()
        .put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", SYSTEM))))
        .put("contents", contents)
        .put("generationConfig", JSONObject().put("maxOutputTokens", 1024).put("responseMimeType", "application/json"))
    var lastErr: Exception = Exception("no model worked")
    for (model in listOf("gemini-2.5-flash", "gemini-2.5-flash-lite", "gemini-3.6-flash")) {
        try {
            val c = URL("https://generativelanguage.googleapis.com/v1beta/models/" + model + ":generateContent")
                .openConnection() as HttpURLConnection
            c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 15000; c.readTimeout = 40000
            c.setRequestProperty("content-type", "application/json")
            c.setRequestProperty("x-goog-api-key", key)
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            val resp = JSONObject(c.inputStream.bufferedReader().readText())
            val raw = resp.getJSONArray("candidates").getJSONObject(0)
                .getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
            return try {
                JSONObject(raw.substring(raw.indexOf('{'), raw.lastIndexOf('}') + 1))
            } catch (e: Exception) { JSONObject().put("speech", raw) }
        } catch (e: Exception) { lastErr = e }
    }
    throw lastErr
}
