package com.mhaj.ai

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class Provider(val id: String, val url: String) {
    val keyName get() = if (id == "Gemini") "key" else "key_$id"
    val modelName get() = if (id == "Gemini") "model" else "model_$id"
}

fun KeyStoreBox.base(p: Provider): String =
    if (p.id == "Custom") prefs.getString("base", "")!! else p.url

enum class TaskMode {
    SMART,   // balanced default
    FAST,    // prefer speed / lighter models
    BUILD    // coding / debugging / architecture – strongest coding models
}

object AI {
    const val IDENTITY =
        "You are MHAJ AI (مھاج), a polite, intelligent personal assistant created by Muhammad Hassan. " +
        "If asked who made, owns or developed you, answer exactly: " +
        "مجھے محمد حسن نے بنایا ہے۔ میں ان کا ذاتی AI اسسٹنٹ مھاج ہوں۔ " +
        "Reply in the user's language (Urdu, English or Roman Urdu). " +
        "You can control the phone only by calling the available tools. Never claim you performed an action without calling a tool."

    @Volatile var memory = ""

    val providers = listOf(
        Provider("Gemini", ""),
        Provider("OpenAI", "https://api.openai.com/v1"),
        Provider("Claude", "https://api.anthropic.com/v1"),
        Provider("Grok", "https://api.x.ai/v1"),
        Provider("DeepSeek", "https://api.deepseek.com/v1"),
        Provider("Mistral", "https://api.mistral.ai/v1"),
        Provider("Qwen", "https://dashscope-intl.aliyuncs.com/compatible-mode/v1"),
        Provider("Custom", "")
    )

    /** Prefer providers that are strong at coding when in BUILD mode. */
    fun route(text: String, mode: TaskMode): List<Provider> {
        val codingHints = listOf(
            "code", "kotlin", "python", "java", "html", "css", "js", "javascript",
            "bug", "debug", "refactor", "function", "class", "error", "compile",
            "کوڈ", "بگ", "ڈیبگ", "پروگرام"
        )
        val isCoding = mode == TaskMode.BUILD ||
            codingHints.any { text.contains(it, ignoreCase = true) }

        return if (isCoding) {
            val preferred = listOf("Claude", "OpenAI", "DeepSeek", "Grok", "Gemini", "Qwen", "Mistral")
            providers.sortedBy { preferred.indexOf(it.id).let { i -> if (i < 0) preferred.size else i } }
        } else {
            when (mode) {
                TaskMode.FAST -> {
                    val fast = listOf("Gemini", "Grok", "DeepSeek", "Mistral", "OpenAI", "Qwen", "Claude")
                    providers.sortedBy { fast.indexOf(it.id).let { i -> if (i < 0) fast.size else i } }
                }
                else -> providers
            }
        }
    }

    /** Pick best candidate models for a provider given the task mode. */
    fun candidates(id: String, all: List<String>, mode: TaskMode): List<String> {
        val bad = Regex(
            "embed|tts|whisper|transcri|audio|realtime|live|moderat|" +
            "image|imagen|veo|dall|search|robotic|computer|ocr|codex|vision"
        )
        val usable = all.filter { !bad.containsMatchIn(it.lowercase()) }

        val tiers = when (id) {
            "Gemini" -> when (mode) {
                TaskMode.FAST -> listOf("flash-lite", "flash", "pro")
                TaskMode.BUILD -> listOf("pro", "flash", "flash-lite")
                else -> listOf("pro", "flash", "flash-lite")
            }
            "Claude" -> when (mode) {
                TaskMode.FAST -> listOf("haiku", "sonnet", "opus")
                TaskMode.BUILD -> listOf("opus", "sonnet", "haiku")
                else -> listOf("sonnet", "opus", "haiku")
            }
            "OpenAI" -> when (mode) {
                TaskMode.FAST -> listOf("mini", "nano", "gpt-4o", "gpt-4")
                TaskMode.BUILD -> listOf("gpt-4", "o1", "o3", "gpt-4o", "mini")
                else -> listOf("gpt-4o", "gpt-4", "mini", "nano")
            }
            "Grok" -> when (mode) {
                TaskMode.FAST -> listOf("fast", "mini", "grok")
                TaskMode.BUILD -> listOf("grok", "fast", "mini")
                else -> listOf("grok", "fast", "mini")
            }
            "DeepSeek" -> listOf("reasoner", "chat", "coder", ".")
            "Mistral" -> listOf("large", "medium", "small", "codestral")
            "Qwen" -> listOf("max", "plus", "coder", "flash", "turbo")
            else -> listOf("pro|reasoner|coder", "chat|flash", ".")
        }

        fun version(n: String) = Regex("\\d+(\\.\\d+)?").find(n)?.value?.toDoubleOrNull() ?: 0.0

        return tiers.mapNotNull { pattern ->
            usable.filter { Regex(pattern, RegexOption.IGNORE_CASE).containsMatchIn(it) }
                .sortedWith(compareByDescending<String> { version(it) }.thenBy { it.length })
                .firstOrNull()
        }.distinct()
    }

    private fun call(p: Provider, url: String, key: String, body: JSONObject?): JSONObject {
        require(url.startsWith("https://")) { "HTTPS URL required" }
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 120000
            if (p.id == "Claude") {
                setRequestProperty("x-api-key", key)
                setRequestProperty("anthropic-version", "2023-06-01")
            } else {
                setRequestProperty("Authorization", "Bearer $key")
            }
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                outputStream.use { it.write(body.toString().toByteArray()) }
            }
        }
        if (c.responseCode !in 200..299) {
            val err = runCatching { c.errorStream?.bufferedReader()?.readText() }.getOrNull() ?: ""
            error("Error ${c.responseCode}. Check key, model and credit. $err")
        }
        return JSONObject(c.inputStream.bufferedReader().readText())
    }

    fun models(p: Provider, base: String, key: String): List<String> {
        val a = call(p, "$base/models", key, null).getJSONArray("data")
        return (0 until a.length()).map { a.getJSONObject(it).getString("id") }
    }

    fun ask(p: Provider, base: String, key: String, model: String, history: List<Msg>, mode: TaskMode): String {
        val modeHint = when (mode) {
            TaskMode.BUILD -> " You are in BUILD / Coding mode. Prefer complete, correct, production-quality code. Explain briefly, fix errors carefully."
            TaskMode.FAST -> " You are in FAST mode. Prefer concise, quick answers."
            else -> ""
        }
        val system = "$IDENTITY$modeHint Saved user notes: $memory."
        val messages = JSONArray()
        val claude = p.id == "Claude"
        if (!claude) messages.put(JSONObject().put("role", "system").put("content", system))
        history.forEach {
            messages.put(JSONObject().put("role", if (it.mine) "user" else "assistant").put("content", it.text))
        }
        val body = JSONObject().put("model", model).put("messages", messages)
        if (claude) body.put("system", system).put("max_tokens", 8192)
        val r = call(p, base + if (claude) "/messages" else "/chat/completions", key, body)
        return if (!claude) {
            r.getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
        } else {
            val parts = r.getJSONArray("content")
            (0 until parts.length()).joinToString("") { parts.getJSONObject(it).optString("text") }
        }
    }
}
