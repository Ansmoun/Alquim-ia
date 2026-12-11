package com.spes.ia

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import com.spes.ia.engine.LlamaEngine
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import android.util.Base64
import com.spes.ia.engine.ModelRegistry
import com.spes.ia.rules.RuleEngine
import com.spes.ia.voz.SttManager
import com.spes.ia.voz.TtsManager
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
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
    @Volatile
    private var engineHandle: Long = 0L
    @Volatile
    private var idCargado: String? = null
    private var importTargetName: String? = null

    private val diagnostico = ArrayDeque<String>()
    private val ultimoRendimiento = JSONObject()

    private fun logDiag(evento: String) {
        val marca = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        synchronized(diagnostico) {
            diagnostico.addLast("[$marca] $evento")
            while (diagnostico.size > 40) diagnostico.removeFirst()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        registry = ModelRegistry(this)
        rules = RuleEngine(this)
        try { tts = TtsManager(this) { evaluarJs(it) } } catch (e: Throwable) { logDiag("TTS no disponible: ${e.message}") }
        try { stt = SttManager(this) { evaluarJs(it) } } catch (e: Throwable) { logDiag("STT no disponible: ${e.message}") }
        LlamaEngine.escuchaTokens = { id, pieza ->
            val json = JSONObject()
            try {
                json.put("id", id)
                json.put("pieza", pieza)
                evaluarJs("window.onChatToken && window.onChatToken(${json.toString()})")
            } catch (_: Exception) { }
        }
        LlamaEngine.escuchaEstado = { id, estado ->
            val json = JSONObject()
            try {
                json.put("id", id)
                json.put("estado", estado)
                evaluarJs("window.onChatEstado && window.onChatEstado(${json.toString()})")
            } catch (_: Exception) { }
        }
        logDiag("app iniciada (puente ${VERSION_PUENTE})")

        webView = WebView(this)
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.allowFileAccess = true
        webView.settings.cacheMode = WebSettings.LOAD_NO_CACHE
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = false
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                if (request.url.host != HOST_ASSETS) return null
                val ruta = request.url.path?.trimStart('/') ?: return null
                if (ruta.isEmpty() || ruta.contains("..")) return null
                if (ruta == FONDO_USUARIO) {
                    val archivo = File(filesDir, FONDO_USUARIO)
                    if (!archivo.isFile) return null
                    return try {
                        val stream = FileInputStream(archivo)
                        val r = WebResourceResponse("image/jpeg", null, stream)
                        r.responseHeaders = mapOf("Cache-Control" to "no-store")
                        r
                    } catch (e: Exception) { null }
                }
                val mime = when (ruta.substringAfterLast('.', "")) {
                    "html" -> "text/html"
                    "js", "mjs" -> "text/javascript"
                    "css" -> "text/css"
                    "json" -> "application/json"
                    "vrm", "vrma", "glb" -> "model/gltf-binary"
                    "png" -> "image/png"
                    "jpg", "jpeg" -> "image/jpeg"
                    "svg" -> "image/svg+xml"
                    else -> "application/octet-stream"
                }
                return try {
                    val stream = assets.open("www/$ruta")
                    val respuesta = WebResourceResponse(mime, if (mime == "text/html") "utf-8" else null, stream)
                    respuesta.responseHeaders = mapOf("Cache-Control" to "no-store, no-cache, must-revalidate")
                    respuesta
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
        webView.loadUrl("https://$HOST_ASSETS/index.html?v=$VERSION_PUENTE")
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
            logDiag(if (ok) "modelo importado: $nombre" else "error importando $nombre")
            Toast.makeText(this, if (ok) "Modelo importado" else "Error al importar", Toast.LENGTH_SHORT).show()
            webView.evaluateJavascript("window.onModelImported($ok)", null)
        }
    }

    private fun queryName(uri: android.net.Uri): String? =
        contentResolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
        }

    /** Carga un GGUF en el motor. Retorna null si ok, o el mensaje de error. */
    private fun cargarModelo(modelo: File): String? {
        if (!LlamaEngine.cargar()) {
            logDiag("ERROR: librería nativa spes-llama no disponible")
            return "librería nativa no disponible"
        }
        logDiag("cargando modelo ${modelo.name}…")
        runOnUiThread { webView.evaluateJavascript("window.onEngineStatus('cargando')", null) }
        val t0 = System.currentTimeMillis()
        val h = try {
            LlamaEngine.loadModel(modelo.absolutePath, registry.contextoDe(modelo), 4)
        } catch (e: Throwable) {
            logDiag("ERROR nativo loadModel: ${e.javaClass.simpleName}: ${e.message}")
            0L
        }
        val dt = System.currentTimeMillis() - t0
        return if (h != 0L) {
            engineHandle = h
            idCargado = registry.idDe(modelo)
            logDiag("modelo listo en ${dt / 1000.0}s (${modelo.name})")
            null
        } else {
            logDiag("ERROR: loadModel devolvió null (${modelo.name})")
            "no se pudo cargar el modelo"
        }
    }

    fun cargarModeloActivo(onDone: (String) -> Unit) {
        executor.execute {
            val respuesta = try {
                val modelo = registry.rutaModeloActivo()
                when {
                    modelo == null -> "sin_modelo"
                    engineHandle != 0L -> "listo"
                    else -> {
                        val err = cargarModelo(modelo)
                        if (err == null) "listo" else "error"
                    }
                }
            } catch (e: Throwable) {
                logDiag("ERROR cargando modelo: ${e.javaClass.simpleName}: ${e.message}")
                "error"
            }
            runOnUiThread { onDone(respuesta) }
        }
    }

    inner class Bridge {
        @JavascriptInterface
        fun version(): String = VERSION_PUENTE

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
        fun diagnostico(): String {
            val out = JSONObject()
            try {
                val logs = JSONArray()
                synchronized(diagnostico) { for (l in diagnostico) logs.put(l) }
                out.put("logs", logs)
                out.put("puente", VERSION_PUENTE)
                out.put("estado", engineStatus())
                val activo = registry.rutaModeloActivo()
                out.put("modelo", activo?.name ?: JSONObject.NULL)
                out.put("modelo_cargado", idCargado ?: JSONObject.NULL)
                out.put("contexto", registry.contextoActivo())
                out.put("ultimas_metricsas", ultimoRendimiento)
            } catch (_: Exception) { }
            return out.toString()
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
                    idCargado = null
                    logDiag("modelo cambiado, descargando motor…")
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
        fun quitarRol(id: String, rol: String): Boolean = registry.quitarRol(id, rol)

        @JavascriptInterface
        fun guardarFondo(dataUrl: String): String {
            return try {
                val base64 = dataUrl.substringAfter("base64,", "")
                if (base64.isEmpty()) return ""
                val bytes = Base64.decode(base64, Base64.DEFAULT)
                FileOutputStream(File(filesDir, FONDO_USUARIO)).use { it.write(bytes) }
                "/$FONDO_USUARIO"
            } catch (e: Exception) { logDiag("ERROR fondo: ${e.message}"); "" }
        }

        @JavascriptInterface
        fun quitarFondo() {
            try { File(filesDir, FONDO_USUARIO).delete() } catch (_: Exception) { }
        }

        @JavascriptInterface
        fun cancelarChat() {
            if (generando.get()) {
                LlamaEngine.cancelar()
                logDiag("generación cancelada por el usuario")
            }
        }

        @JavascriptInterface
        fun chat(id: String, messagesJson: String, maxTokens: Int, temperature: Float) {
            chatRol(id, messagesJson, maxTokens, temperature, "auto")
        }

        @JavascriptInterface
        fun chatRol(id: String, messagesJson: String, maxTokens: Int, temperature: Float, rol: String) {
            executor.execute {
                val respuesta = JSONObject()
                try {
                    // Rol → modelo: coordinador (rápido, juegos/reacciones) o
                    // cerebro (conversación compleja). Sin modelo con ese rol se
                    // usa el activo. Solo un modelo importado = sin cambios.
                    val textoUsuario = try {
                        val arr = JSONArray(messagesJson)
                        var t = ""
                        for (i in arr.length() - 1 downTo 0) {
                            if (arr.getJSONObject(i).optString("role") == "user") {
                                t = arr.getJSONObject(i).optString("content"); break
                            }
                        }
                        t
                    } catch (e: Exception) { "" }
                    val rolResuelto = when (rol) {
                        "coordinador", "cerebro" -> rol
                        else -> if (messagesJson.length > 900 || textoUsuario.length > 140) "cerebro" else "coordinador"
                    }
                    var modelo = registry.modeloConRol(rolResuelto) ?: registry.rutaModeloActivo()
                    if (modelo == null) {
                        respuesta.put("error", "No hay modelo cargado: importa un .gguf en ⚙ → Modelos")
                    } else {
                        val idPedido = registry.idDe(modelo)
                        if (engineHandle == 0L || idCargado != idPedido) {
                            if (engineHandle != 0L) {
                                logDiag("cambio por rol '$rolResuelto': ${idCargado ?: "?"} → ${registry.nombreDe(idPedido)}")
                                LlamaEngine.freeModel(engineHandle)
                                engineHandle = 0L
                                idCargado = null
                            }
                            val err = cargarModelo(modelo)
                            if (err != null) respuesta.put("error", err)
                        }
                        if (!respuesta.has("error")) {
                            generando.set(true)
                            // Recorte de historial: system primero, últimos 14 mensajes.
                            val mensajes = JSONArray(messagesJson)
                            val recortado = JSONArray()
                            val sistema = mensajes.length() > 0 &&
                                mensajes.getJSONObject(0).optString("role") == "system"
                            if (sistema) recortado.put(mensajes.getJSONObject(0))
                            val desde = maxOf(if (sistema) 1 else 0, mensajes.length() - 14)
                            for (i in desde until mensajes.length()) recortado.put(mensajes.getJSONObject(i))
                            val roles = ArrayList<String>(recortado.length())
                            val contenidos = ArrayList<String>(recortado.length())
                            for (i in 0 until recortado.length()) {
                                val m = recortado.getJSONObject(i)
                                roles.add(m.optString("role", "user"))
                                contenidos.add(m.optString("content", ""))
                            }
                            logDiag("chat: ${roles.size} mensajes al motor (rol $rolResuelto, modelo ${registry.nombreDe(idPedido)})")
                            try {
                                val bruto = LlamaEngine.completion(
                                    engineHandle, id,
                                    roles.toTypedArray(), contenidos.toTypedArray(),
                                    maxTokens, temperature)
                                val json = JSONObject(bruto)
                                if (json.has("error")) {
                                    respuesta.put("error", json.getString("error"))
                                    logDiag("chat: error del motor: ${json.getString("error")}")
                                } else {
                                    val texto = json.optString("texto", "")
                                    val tokens = json.optInt("tokens", 0)
                                    val ms = json.optLong("ms", 0)
                                    val primerMs = json.optLong("primer_ms", ms)
                                    if (tokens > 0 && ms > 0) {
                                        ultimoRendimiento.put("tokens", tokens)
                                        ultimoRendimiento.put("ms", ms)
                                        ultimoRendimiento.put("tps", String.format(Locale.US, "%.1f", tokens * 1000.0 / ms))
                                    }
                                    logDiag("chat: $tokens tokens en ${ms / 1000.0}s " +
                                        "(prompt ${json.optInt("prompt_n", -1)} tok, cache ${json.optInt("cache_n", 0)}, " +
                                        "primer token: ${primerMs}ms, plantilla: ${json.optString("plantilla", "?")})")
                                    respuesta.put("content", texto)
                                    respuesta.put("tokens", tokens)
                                    respuesta.put("ms", ms)
                                    respuesta.put("primer_ms", primerMs)
                                    respuesta.put("prompt_n", json.optInt("prompt_n", 0))
                                    respuesta.put("cache_n", json.optInt("cache_n", 0))
                                    respuesta.put("plantilla", json.optString("plantilla", ""))
                                    respuesta.put("modelo", registry.nombreDe(idPedido))
                                }
                            } finally {
                                generando.set(false)
                            }
                        }
                    }
                } catch (e: Throwable) {
                    respuesta.put("error", e.message ?: "error del motor (${e.javaClass.simpleName})")
                    logDiag("chat: excepción: ${e.javaClass.simpleName}: ${e.message}")
                }
                runOnUiThread {
                    webView.evaluateJavascript(
                        "window.onChatResult('$id', ${respuesta.toString()})", null)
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
        LlamaEngine.escuchaTokens = null
        tts?.liberar()
        stt?.liberar()
        super.onDestroy()
    }

    companion object {
        private const val REQ_IMPORT = 1001
        private const val REQ_MIC = 1002
        private const val HOST_ASSETS = "appassets.local"
        const val VERSION_PUENTE = "4.3.0"
        const val FONDO_USUARIO = "fondo-usuario.jpg"
    }
}
