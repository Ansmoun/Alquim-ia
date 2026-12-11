package com.spes.ia.voz

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import org.json.JSONObject

class SttManager(context: Context, private val js: (String) -> Unit) : RecognitionListener {

    private val appContext: Context = context.applicationContext
    private val recog = SpeechRecognizer.createSpeechRecognizer(appContext)

    init {
        recog.setRecognitionListener(this)
    }

    fun disponible(): Boolean = SpeechRecognizer.isRecognitionAvailable(appContext)

    fun iniciar() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-ES")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }
        recog.startListening(intent)
    }

    fun parar() {
        recog.stopListening()
    }

    fun liberar() {
        recog.destroy()
    }

    override fun onReadyForSpeech(params: Bundle?) {
        js("window.onEscuchaListo && window.onEscuchaListo()")
    }

    override fun onRmsChanged(rmsdB: Float) {
        val v = (rmsdB * 10).toInt() / 10f
        js("window.onEscuchaRms && window.onEscuchaRms($v)")
    }

    override fun onPartialResults(parciales: Bundle?) {
        val texto = parciales?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: return
        js("window.onEscuchaParcial && window.onEscuchaParcial(${JSONObject.quote(texto)})")
    }

    override fun onResults(resultados: Bundle?) {
        val texto = resultados?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: return
        js("window.onEscuchaFinal && window.onEscuchaFinal(${JSONObject.quote(texto)})")
    }

    override fun onError(codigo: Int) {
        js("window.onEscuchaError && window.onEscuchaError($codigo)")
    }

    override fun onBeginningOfSpeech() {}
    override fun onBufferReceived(buffer: ByteArray?) {}
    override fun onEndOfSpeech() {
        js("window.onEscuchaFinAudio && window.onEscuchaFinAudio()")
    }

    override fun onEvent(tipo: Int, params: Bundle?) {}
}
