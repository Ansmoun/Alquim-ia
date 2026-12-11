package com.spes.ia

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import com.spes.ia.engine.LlamaServer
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
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : Activity() {

    private lateinit var webView: WebView
    private lateinit var registry: ModelRegistry
    private lateinit var rules: RuleEngine
    private var tts: TtsManager? = null
    private var stt: SttManager? = null
    private var micPendiente = false
    private val executor = Executors.newSingleThreadExecutor()
    @Volatile
    private var estadoServidor = "sin_modelo"
    @Volatile
    private var idCargado: String? = null
    private var importTargetName: String? = null
    private var importEsImagen = false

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
        logDiag("app iniciada (puente ${VERSION_PUENTE})")

        webView = WebView(this)
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.allowFileAccess = true
        webView.settings.cacheMode = WebSettings.LOAD_NO_CACHE
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = false
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                // La página se sirve desde el origen del servidor (http://127.0.0.1:puerto)
                // para que el chat sea same-origin: sin CORS, sin mixed content.
                // Las rutas del API pasan al servidor real; el resto son assets locales.
                if (request.url.host != HOST_ASSETS) return null
                val ruta = request.url.path?.trimStart('/') ?: return null
                if (ruta.isEmpty() || ruta.contains("..")) return null
                if (ruta.startsWith("v1/") || ruta.startsWith("slots/") ||
                    ruta == "health" || ruta == "props" || ruta == "metrics") return null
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
                importEsImagen = params.acceptTypes?.any { it.contains("image") } == true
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
        webView.loadUrl("http://$HOST_ASSETS:$PUERTO_SERVIDOR/index.html?v=$VERSION_PUENTE")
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
        if (importEsImagen) {
            callback?.onReceiveValue(null)
            val ok = guardarFondoDesdeUri(uri)
            runOnUiThread {
                logDiag(if (ok) "fondo guardado" else "error guardando fondo")
                Toast.makeText(this, if (ok) "Fondo guardado" else "Error al importar", Toast.LENGTH_SHORT).show()
                webView.evaluateJavascript("window.onFondoImportado && window.onFondoImportado(${if (ok) "'/$FONDO_USUARIO'" else "''"})", null)
            }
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

    /** Decodifica la imagen elegida, la reescala y la guarda como fondo del avatar. */
    private fun guardarFondoDesdeUri(uri: android.net.Uri): Boolean {
        return try {
            val opciones = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opciones) }
                ?: return false
            var muestra = 1
            while (maxOf(opciones.outWidth, opciones.outHeight) / (muestra * 2) >= 1440) muestra *= 2
            val bmp = contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, android.graphics.BitmapFactory.Options().apply { inSampleSize = muestra })
            } ?: return false
            FileOutputStream(File(filesDir, FONDO_USUARIO)).use { out ->
                bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, out)
            }
            bmp.recycle()
            true
        } catch (e: Exception) {
            logDiag("ERROR fondo: ${e.message}")
            false
        }
    }

    private fun archivosConfig(): File = File(filesDir, "config.json")

    /** LlamaServer.viva() blindado: en Robolectric no hay nativa. */
    private fun servidorViva(): Boolean = try {
        LlamaServer.viva()
    } catch (e: Throwable) {
        logDiag("nativa no disponible: ${e.message}")
        false
    }

    private fun leerConfig(): JSONObject {
        val def = JSONObject()
            .put("systemPrompt", "Eres Aria, una IA con avatar que vive en el teléfono del usuario. " +
                "Responde en español, conciso y cálido. Puedes empezar tu respuesta con una etiqueta " +
                "de emoción así: [emoción: happy|sad|angry|relaxed|surprised|neutral].")
            .put("maxTokens", 512)
            .put("temperature", 0.7)
            .put("puerto", PUERTO_SERVIDOR)
            .put("hilos", 4)
        return try {
            val json = JSONObject(archivosConfig().readText())
            for (k in def.keys()) if (!json.has(k)) json.put(k, def.get(k))
            json
        } catch (e: Exception) { def }
    }

    /** GET /health del servidor embebido. null = sin conexión. */
    private fun salud(puerto: Int): Int? = try {
        val conn = URL("http://127.0.0.1:$puerto/health").openConnection() as HttpURLConnection
        conn.connectTimeout = 1000
        conn.readTimeout = 1000
        try { conn.responseCode } finally { conn.disconnect() }
    } catch (e: Exception) { null }

    /** Arranca llama-server embebido con el modelo dado y espera /health. */
    private fun arrancarServidor(modelo: File): String? {
        val config = leerConfig()
        val puerto = config.optInt("puerto", PUERTO_SERVIDOR)
        val hilos = config.optInt("hilos", 4)
        val contexto = registry.contextoDe(modelo)
        logDiag("iniciando servidor embebido con ${modelo.name}…")
        runOnUiThread { webView.evaluateJavascript("window.onEngineStatus('cargando')", null) }
        if (servidorViva()) {
            LlamaServer.detener()
            val t0 = System.currentTimeMillis()
            while (LlamaServer.viva() && System.currentTimeMillis() - t0 < 15000) {
                Thread.sleep(150)
            }
        }
        val codigo = try {
            LlamaServer.arrancar(arrayOf(
                "--host", "127.0.0.1",
                "--port", puerto.toString(),
                "-m", modelo.absolutePath,
                "-c", contexto.toString(),
                "-t", hilos.toString(),
                "-ngl", "0",
                "-nr",
                "--metrics",
                "--alias", registry.nombreDe(registry.idDe(modelo)),
            ))
        } catch (e: Throwable) {
            logDiag("ERROR nativo arrancar: ${e.javaClass.simpleName}: ${e.message}")
            return "librería nativa no disponible"
        }
        if (codigo != 0) return "el servidor ya está en marcha ($codigo)"
        val t1 = System.currentTimeMillis()
        while (System.currentTimeMillis() - t1 < 60000) {
            if (!servidorViva()) {
                logDiag("ERROR: el servidor terminó durante la carga")
                return "el servidor terminó durante la carga del modelo"
            }
            val s = salud(puerto)
            if (s != null && s < 500) {
                logDiag("servidor listo en ${(System.currentTimeMillis() - t1) / 1000.0}s (${modelo.name})")
                return null
            }
            Thread.sleep(300)
        }
        logDiag("ERROR: timeout esperando /health")
        return "el servidor no respondió a tiempo"
    }

    fun cargarModeloActivo(onDone: (String) -> Unit) {
        executor.execute {
            val respuesta = try {
                val modelo = registry.rutaModeloActivo()
                when {
                    modelo == null -> "sin_modelo"
                    else -> {
                        val err = arrancarServidor(modelo)
                        if (err == null) {
                            idCargado = registry.idDe(modelo)
                            "listo"
                        } else "error"
                    }
                }
            } catch (e: Throwable) {
                logDiag("ERROR cargando modelo: ${e.javaClass.simpleName}: ${e.message}")
                "error"
            }
            estadoServidor = respuesta
            runOnUiThread { onDone(respuesta) }
        }
    }

    inner class Bridge {
        @JavascriptInterface
        fun version(): String = VERSION_PUENTE

        @JavascriptInterface
        fun engineStatus(): String = estadoServidor

        @JavascriptInterface
        fun diagnostico(): String {
            val out = JSONObject()
            try {
                val logs = JSONArray()
                synchronized(diagnostico) { for (l in diagnostico) logs.put(l) }
                out.put("logs", logs)
                out.put("puente", VERSION_PUENTE)
                out.put("estado", estadoServidor)
                val activo = registry.rutaModeloActivo()
                out.put("modelo", activo?.name ?: JSONObject.NULL)
                out.put("modelo_cargado", idCargado ?: JSONObject.NULL)
                out.put("contexto", registry.contextoActivo())
                out.put("servidor_vivo", servidorViva())
                out.put("puerto", leerConfig().optInt("puerto", PUERTO_SERVIDOR))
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
        fun getConfig(): String = leerConfig().toString()

        @JavascriptInterface
        fun guardarConfig(json: String): Boolean = try {
            val entrada = JSONObject(json)
            val actual = leerConfig()
            for (k in entrada.keys()) actual.put(k, entrada.get(k))
            archivosConfig().writeText(actual.toString())
            true
        } catch (e: Exception) {
            logDiag("ERROR config: ${e.message}")
            false
        }

        @JavascriptInterface
        fun listModels(): String = registry.list()

        @JavascriptInterface
        fun activarModelo(id: String): Boolean = registry.activar(id).also { ok ->
            if (ok) {
                executor.execute {
                    idCargado = null
                    logDiag("modelo cambiado, reiniciando servidor…")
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
        try { LlamaServer.detener() } catch (_: Throwable) { }
        tts?.liberar()
        stt?.liberar()
        super.onDestroy()
    }

    companion object {
        private const val REQ_IMPORT = 1001
        private const val REQ_MIC = 1002
        private const val HOST_ASSETS = "127.0.0.1"
        const val VERSION_PUENTE = "5.0.0"
        const val FONDO_USUARIO = "fondo-usuario.jpg"
        const val PUERTO_SERVIDOR = 8741
    }
}
