package com.mhaj.ai

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object Gemini {
    private const val BASE = "https://generativelanguage.googleapis.com/v1beta"

    private fun open(path: String, key: String) =
        (URL("$BASE/$path").openConnection() as HttpURLConnection).apply {
            setRequestProperty("x-goog-api-key", key)
            connectTimeout = 15000
            readTimeout = 120000
        }

    private fun HttpURLConnection.check() {
        if (responseCode !in 200..299) {
            val err = runCatching { errorStream?.bufferedReader()?.readText() }.getOrNull() ?: ""
            error("Gemini error $responseCode. Check key, model and quota. $err")
        }
    }

    fun models(key: String): List<String> {
        val c = open("models?pageSize=1000", key)
        c.check()
        val a = JSONObject(c.inputStream.bufferedReader().readText()).getJSONArray("models")
        return (0 until a.length())
            .map { a.getJSONObject(it) }
            .filter {
                it.optJSONArray("supportedGenerationMethods")
                    ?.toString()?.contains("generateContent") == true
            }
            .map { it.getString("name").removePrefix("models/") }
    }

    private fun turn(role: String, text: String) =
        JSONObject()
            .put("role", role)
            .put("parts", JSONArray().put(JSONObject().put("text", text)))

    fun stream(
        key: String,
        model: String,
        history: List<Msg>,
        mode: TaskMode,
        onText: (String) -> Unit,
        onTool: (String, JSONObject) -> Unit
    ) {
        val modeHint = when (mode) {
            TaskMode.BUILD -> " You are in BUILD / Coding mode. Prefer complete, correct code."
            TaskMode.FAST -> " You are in FAST mode. Be concise."
            else -> ""
        }
        val systemText =
            "${AI.IDENTITY}$modeHint Saved user notes: ${AI.memory}. " +
            "Reply in the user's language: Urdu, English or Roman Urdu. " +
            "Use tools for phone actions and never claim an action you did not call a tool for."

        val body = JSONObject()
            .put("systemInstruction", turn("user", systemText))
            .put("contents", JSONArray(history.map { turn(if (it.mine) "user" else "model", it.text) }))
            .put("tools", JSONArray().put(JSONObject().put("functionDeclarations", Phone.declarations())))

        val c = open("models/$model:streamGenerateContent?alt=sse", key)
        c.requestMethod = "POST"
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        c.check()

        c.inputStream.bufferedReader().useLines { lines ->
            lines.filter { it.startsWith("data: ") }.forEach { line ->
                val parts = JSONObject(line.drop(6))
                    .optJSONArray("candidates")
                    ?.optJSONObject(0)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts") ?: return@forEach
                for (i in 0 until parts.length()) {
                    val p = parts.getJSONObject(i)
                    p.optJSONObject("functionCall")?.let {
                        onTool(it.getString("name"), it.optJSONObject("args") ?: JSONObject())
                    }
                    if (!p.optBoolean("thought") && p.has("text")) {
                        onText(p.getString("text"))
                    }
                }
            }
        }
    }
}
