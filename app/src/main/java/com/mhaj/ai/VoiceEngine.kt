package com.mhaj.ai

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import java.util.Locale

/**
 * Best-effort high quality TTS for Urdu + English.
 *
 * Uses Google TTS engine when available.
 * Voice: medium-young (approx 7–12 yr boy) — not too thin, not deep.
 * Prefers Urdu script; cleans Roman/code so words are not mangled.
 */
class VoiceEngine(
    private val context: Context,
    private val onReady: () -> Unit = {},
    private val onStart: (String?) -> Unit = {},
    private val onDone: (String?) -> Unit = {},
    private val onError: (String?) -> Unit = {}
) {
    private var tts: TextToSpeech? = null
    private var ready = false

    private val targetPitch = 1.18f
    private val targetRate = 0.95f

    fun init() {
        tts = TextToSpeech(context, { status ->
            if (status == TextToSpeech.SUCCESS) {
                configure()
                ready = true
                onReady()
            } else {
                tts = TextToSpeech(context) { s2 ->
                    if (s2 == TextToSpeech.SUCCESS) {
                        configure()
                        ready = true
                        onReady()
                    }
                }
            }
        }, "com.google.android.tts")

        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = onStart(utteranceId)
            override fun onDone(utteranceId: String?) = onDone(utteranceId)
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) = onError(utteranceId)
            override fun onError(utteranceId: String?, errorCode: Int) = onError(utteranceId)
        })
    }

    private fun configure() {
        val engine = tts ?: return
        val locales = listOf(
            Locale("ur", "PK"),
            Locale("ur", "IN"),
            Locale("ur"),
            Locale.US
        )
        var langOk = false
        for (loc in locales) {
            val r = engine.setLanguage(loc)
            if (r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED) {
                langOk = true
                break
            }
        }
        if (!langOk) engine.language = Locale.US
        engine.setPitch(targetPitch)
        engine.setSpeechRate(targetRate)
        pickBestVoice(engine)
    }

    private fun pickBestVoice(engine: TextToSpeech) {
        try {
            val voices = engine.voices ?: return
            val preferred = voices.filter { v ->
                val tag = v.locale.toLanguageTag().lowercase()
                val name = v.name.lowercase()
                (tag.startsWith("ur") || name.contains("urdu") || name.contains("hindi") ||
                    name.contains("en-us") || name.contains("en-in")) &&
                    !name.contains("network")
            }.sortedWith(
                compareByDescending<Voice> { it.quality }
                    .thenByDescending { it.locale.language == "ur" }
                    .thenBy { it.name }
            )
            val best = preferred.firstOrNull()
                ?: voices.filter { it.quality >= Voice.QUALITY_HIGH }.maxByOrNull { it.quality }
            if (best != null) {
                engine.voice = best
                engine.setPitch(targetPitch)
                engine.setSpeechRate(targetRate)
            }
        } catch (_: Exception) { }
    }

    fun prepare(text: String): String {
        return text
            .replace(Regex("```[\\s\\S]*?```"), " ")
            .replace(Regex("`[^`]+`"), " ")
            .replace(Regex("#{1,6}\\s*"), "")
            .replace(Regex("\\*\\*|__|\\*|_~~|~~"), "")
            .replace(Regex("\\[([^]]+)]\\([^)]+\\)"), "$1")
            .replace(Regex("⚡️[^\\n]*"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    fun speak(text: String, utteranceId: String = "mhaj") {
        val engine = tts ?: return
        if (!ready) return
        val clean = prepare(text)
        if (clean.isBlank()) return
        engine.setPitch(targetPitch)
        engine.setSpeechRate(targetRate)
        val hasUrdu = clean.any { it in '\u0600'..'\u06FF' }
        if (hasUrdu) {
            val r = engine.setLanguage(Locale("ur", "PK"))
            if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
                engine.setLanguage(Locale("ur", "IN"))
            }
        } else {
            engine.setLanguage(Locale.US)
        }
        val params = Bundle()
        params.putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, utteranceId)
        engine.speak(clean, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
    }

    fun stop() { tts?.stop() }

    fun shutdown() {
        tts?.stop()
        tts?.shutdown()
        tts = null
        ready = false
    }

    fun isSpeaking(): Boolean = tts?.isSpeaking == true
}
