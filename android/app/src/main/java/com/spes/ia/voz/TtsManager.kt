package com.spes.ia.voz

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

class TtsManager(context: Context, private val js: (String) -> Unit) : TextToSpeech.OnInitListener {

    private val tts = TextToSpeech(context.applicationContext, this)
    private var listo = false

    override fun onInit(estado: Int) {
        listo = estado == TextToSpeech.SUCCESS
        if (listo) {
            tts.language = Locale.forLanguageTag("es-ES")
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {
                    js("window.onTtsInicio && window.onTtsInicio()")
                }

                override fun onRangeStart(id: String?, inicio: Int, fin: Int, marco: Int) {
                    js("window.onTtsRango && window.onTtsRango($inicio, $fin)")
                }

                @Deprecated("Deprecated in Java")
                override fun onDone(id: String?) {
                    js("window.onTtsFin && window.onTtsFin()")
                }

                @Deprecated("Deprecated in Java")
                override fun onError(id: String?) {
                    js("window.onTtsFin && window.onTtsFin()")
                }
            })
        }
        js("window.onTtsListo && window.onTtsListo($listo)")
    }

    fun listar(): String {
        val arr = JSONArray()
        if (!listo) return arr.toString()
        for (v in tts.voices ?: emptySet<Voice>()) {
            arr.put(
                JSONObject()
                    .put("nombre", v.name)
                    .put("idioma", v.locale.toLanguageTag())
                    .put("red", v.isNetworkConnectionRequired)
            )
        }
        return arr.toString()
    }

    fun configurar(voz: String?, velocidad: Float, tono: Float): Boolean {
        if (!listo) return false
        if (voz != null) {
            val v = tts.voices?.firstOrNull { it.name == voz }
            if (v != null) tts.voice = v
        }
        tts.setSpeechRate(velocidad)
        tts.setPitch(tono)
        return true
    }

    fun hablar(texto: String) {
        if (!listo) return
        tts.stop()
        tts.speak(texto, TextToSpeech.QUEUE_FLUSH, null, "avatar")
    }

    fun parar() {
        if (listo) tts.stop()
    }

    fun liberar() {
        tts.shutdown()
    }
}
