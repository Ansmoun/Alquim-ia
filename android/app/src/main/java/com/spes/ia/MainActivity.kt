package com.spes.ia

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import com.spes.ia.engine.LlamaEngine
import com.spes.ia.engine.ModelRegistry
import com.spes.ia.rules.RuleEngine
import com.spes.ia.voz.SttManager
import com.spes.ia.voz.TtsManager
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : Activity() {

    private lateinit var webView: WebView
    private lateinit var registry: ModelRegistry
    private lateinit var rules: RuleEngine
    private var tts: TtsManager? = null
    private var stt: SttManager? = null
    private var micPendiente = false
    private val executor = Executors.newSingleThreadExecutor()
    private val generando = AtomicBoolean(false)
    private var engineHandle: Long = 0L
    private var importTargetName: String? = null

    private val historial = JSONArray()

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        registry = ModelRegistry(this)
        rules = RuleEngine(this)
        try { tts = TtsManager(this) { evaluarJs(it) } } catch (e: Throwable) { }
        try { stt = SttManager(this) { evaluarJs(it) } } catch (e: Throwable) { }

        webView = WebView(this)
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.allowFileAccess = true
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = false
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                if (request.url.host != HOST_ASSETS) return null
                val ruta = request.url.path?.trimStart('/') ?: return null
                if (ruta.isEmpty() || ruta.contains("..")) return null
                val mime = when (ruta.substringAfterLast('.', "")) {
                    "html" -> "text/html"
                    "js", "mjs" -> "text/javascript"
                    "css" -> "text/css"
                    "json" -> "application/json"
                    "vrm" -> "model/gltf-binary"
                    "png" -> "image/png"
                    "jpg", "jpeg" -> "image/jpeg"
                    "svg" -> "image/svg+xml"
                    else -> "application/octet-stream"
                }
                return try {
                    val stream = assets.open("www/$ruta")
                    WebResourceResponse(mime, if (mime == "text/html") "utf-8" else null, stream)
                } catch (e: Exception) { null }
            }
        }
        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                view: WebView, callback: android.webkit.ValueCallback<Array<android.net.Uri>>,
                params: FileChooserParams
            ): Boolean {
                importTargetName = null
                try {
                    val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "*/*"
                    }
                    startActivityForResult(intent, REQ_IMPORT)
                } catch (e: Exception) {
                    Toast.makeText(this@MainActivity, "No se pudo abrir el selector", Toast.LENGTH_SHORT).show()
                    return false
                }
                pendingFileChooser = callback
                return true
            }
        }
        webView.addJavascriptInterface(Bridge(), "Android")
        webView.loadUrl("https://$HOST_ASSETS/index.html")
        setContentView(webView)
    }

    private var pendingFileChooser: android.webkit.ValueCallback<Array<android.net.Uri>>? = null

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_IMPORT) return
        val callback = pendingFileChooser
        pendingFileChooser = null
        val uri = if (resultCode == RESULT_OK) data?.data else null
        if (uri == null) {
            callback?.onReceiveValue(null)
            runOnUiThread { webView.evaluateJavascript("window.onModelImported(false)", null) }
            return
        }
        val nombre = importTargetName ?: queryName(uri) ?: "modelo.gguf"
        val ok = try {
            registry.importar(nombre) { out -> contentResolver.openInputStream(uri)!!.copyTo(out) }
        } catch (e: Exception) { false }
        callback?.onReceiveValue(null)
        runOnUiThread {
            Toast.makeText(this, if (ok) "Modelo importado" else "Error al importar", Toast.LENGTH_SHORT).show()
            webView.evaluateJavascript("window.onModelImported($ok)", null)
        }
    }

    private fun queryName(uri: android.net.Uri): String? =
        contentResolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
        }

    private fun construirPrompt(messages: JSONArray): String {
        val sb = StringBuilder()
        for (i in 0 until messages.length()) {
            val m = messages.getJSONObject(i)
            sb.append("<|im_start|>").append(m.optString("role", "user")).append('\n')
                .append(m.optString("content", "")).append("<|im_end|>\n")
        }
        sb.append("<|im_start|>assistant\n")
        return sb.toString()
    }

    fun cargarModeloActivo(onDone: (String) -> Unit) {
        executor.execute {
            val respuesta = try {
                val modelo = registry.rutaModeloActivo()
                when {
                    modelo == null -> "sin_modelo"
                    engineHandle != 0L -> "listo"
                    else -> {
                        val h = LlamaEngine.loadModel(
                            modelo.absolutePath, registry.contextoActivo(), 4)
                        if (h != 0L) { engineHandle = h; "listo" } else "error"
                    }
                }
            } catch (e: Exception) { "error" }
            runOnUiThread { onDone(respuesta) }
        }
    }

    inner class Bridge {
        @JavascriptInterface
        fun engineStatus(): String {
            if (generando.get()) return "generando"
            val activo = registry.rutaModeloActivo()
            return when {
                engineHandle != 0L -> "listo"
                activo == null -> "sin_modelo"
                else -> "modelo_pendiente"
            }
        }

        @JavascriptInterface
        fun cargarModelo() {
            cargarModeloActivo { estado ->
                webView.evaluateJavascript("window.onEngineStatus('$estado')", null)
            }
        }

        @JavascriptInterface
        fun listModels(): String = registry.list()

        @JavascriptInterface
        fun activarModelo(id: String): Boolean = registry.activar(id).also { ok ->
            if (ok) {
                executor.execute {
                    LlamaEngine.freeModel(engineHandle)
                    engineHandle = 0L
                    cargarModeloActivo { estado ->
                        runOnUiThread { webView.evaluateJavascript("window.onEngineStatus('$estado')", null) }
                    }
                }
            }
        }

        @JavascriptInterface
        fun quitarModelo(id: String): Boolean = registry.quitar(id)

        @JavascriptInterface
        fun asignarRol(id: String, rol: String): Boolean = registry.guardarRol(id, rol)

        @JavascriptInterface
        fun chat(id: String, messagesJson: String, maxTokens: Int, temperature: Float) {
            executor.execute {
                val mensaje = try {
                    val estado = engineStatus()
                    if (estado != "listo") {
                        JSONObject().put("error", "motor no listo ($estado)")
                    } else {
                        generando.set(true)
                        val prompt = construirPrompt(JSONArray(messagesJson))
                        val texto = LlamaEngine.completion(engineHandle, prompt, maxTokens, temperature)
                        generando.set(false)
                        if (texto.isBlank()) {
                            JSONObject().put("error", "el motor no generó texto")
                        } else {
                            JSONObject().put("content", texto)
                        }
                    }
                } catch (e: Exception) {
                    generando.set(false)
                    JSONObject().put("error", e.message ?: "error del motor")
                }
                runOnUiThread {
                    webView.evaluateJavascript(
                        "window.onChatResult('$id', ${mensaje.toString()})", null)
                }
            }
        }

        @JavascriptInterface
        fun ruleTrigger(tipo: String, valor: String): String = rules.evaluar(tipo, valor)

        @JavascriptInterface
        fun leerReglas(): String = rules.leer()

        @JavascriptInterface
        fun escribirReglas(json: String): Boolean = rules.escribir(json)

        @JavascriptInterface
        fun ttsListar(): String = tts?.listar() ?: "[]"

        @JavascriptInterface
        fun ttsConfigurar(voz: String?, velocidad: Float, tono: Float): Boolean =
            tts?.configurar(voz, velocidad, tono) ?: false

        @JavascriptInterface
        fun ttsHablar(texto: String) = tts?.hablar(texto)

        @JavascriptInterface
        fun ttsParar() = tts?.parar()

        @JavascriptInterface
        fun sttDisponible(): Boolean = stt?.disponible() ?: false

        @JavascriptInterface
        fun sttIniciar() {
            if (stt == null) {
                evaluarJs("window.onEscuchaError && window.onEscuchaError(-2)")
                return
            }
            val permiso = android.Manifest.permission.RECORD_AUDIO
            if (checkSelfPermission(permiso) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                stt?.iniciar()
            } else {
                micPendiente = true
                requestPermissions(arrayOf(permiso), REQ_MIC)
            }
        }

        @JavascriptInterface
        fun sttParar() = stt?.parar()
    }

    private fun evaluarJs(expr: String) {
        if (!::webView.isInitialized) return
        runOnUiThread { webView.evaluateJavascript(expr, null) }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permisos: Array<out String>, resultados: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permisos, resultados)
        if (requestCode != REQ_MIC) return
        if (resultados.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED && micPendiente) {
            micPendiente = false
            stt?.iniciar()
        } else {
            evaluarJs("window.onEscuchaError && window.onEscuchaError(-1)")
        }
    }

    override fun onDestroy() {
        tts?.liberar()
        stt?.liberar()
        super.onDestroy()
    }

    companion object {
        private const val REQ_IMPORT = 1001
        private const val REQ_MIC = 1002
        private const val HOST_ASSETS = "appassets.local"
    }
}
