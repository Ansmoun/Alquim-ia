package com.spes.ia.engine

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.OutputStream

class ModelRegistry(context: Context) {

    private val dir = File(context.filesDir, "modelos").apply { mkdirs() }
    private val prefs: SharedPreferences = context.getSharedPreferences("spes", Context.MODE_PRIVATE)

    fun list(): String {
        val arr = JSONArray()
        dir.listFiles { f -> f.isDirectory }?.sortedBy { it.name }?.forEach { d ->
            val manifestFile = File(d, "manifest.json")
            val obj = if (manifestFile.exists()) {
                try { JSONObject(manifestFile.readText()) } catch (e: Exception) { JSONObject() }
            } else JSONObject()
            obj.put("id", d.name)
            if (!obj.has("nombre")) obj.put("nombre", d.name)
            if (!obj.has("roles")) obj.put("roles", JSONArray().put("chat"))
            obj.put("gguf", d.listFiles { f -> f.name.endsWith(".gguf") }?.firstOrNull()?.name ?: "")
            obj.put("activo", prefs.getString("modelo_activo", "") == d.name)
            arr.put(obj)
        }
        return arr.toString()
    }

    fun importar(nombreArchivo: String, abrir: (OutputStream) -> Unit): Boolean {
        if (!nombreArchivo.endsWith(".gguf")) return false
        val id = nombreArchivo.removeSuffix(".gguf").replace(Regex("[^A-Za-z0-9._-]"), "_")
        val paquete = File(dir, id).apply { mkdirs() }
        val destino = File(paquete, nombreArchivo)
        if (destino.exists()) return true
        abrir(destino.outputStream())
        val manifest = File(paquete, "manifest.json")
        if (!manifest.exists()) {
            manifest.writeText(
                JSONObject()
                    .put("tipo", "modelo")
                    .put("id", id)
                    .put("nombre", id)
                    .put("roles", JSONArray().put("chat"))
                    .put("contexto", 4096)
                    .toString(2)
            )
        }
        return true
    }

    fun quitar(id: String): Boolean {
        if (prefs.getString("modelo_activo", "") == id) prefs.edit().remove("modelo_activo").apply()
        return File(dir, id).deleteRecursively()
    }

    fun activar(id: String): Boolean {
        val paquete = File(dir, id)
        if (!paquete.isDirectory) return false
        prefs.edit().putString("modelo_activo", id).apply()
        return true
    }

    fun guardarRol(id: String, rol: String): Boolean {
        val manifest = File(File(dir, id), "manifest.json")
        if (!manifest.exists()) return false
        return try {
            val obj = JSONObject(manifest.readText())
            val roles = JSONArray()
            obj.optJSONArray("roles")?.let { r -> for (i in 0 until r.length()) roles.put(r.getString(i)) }
            if (!roles.toString().contains("\"$rol\"")) roles.put(rol)
            obj.put("roles", roles)
            manifest.writeText(obj.toString(2))
            true
        } catch (e: Exception) { false }
    }

    fun quitarRol(id: String, rol: String): Boolean {
        val manifest = File(File(dir, id), "manifest.json")
        if (!manifest.exists()) return false
        return try {
            val obj = JSONObject(manifest.readText())
            val roles = JSONArray()
            obj.optJSONArray("roles")?.let { r ->
                for (i in 0 until r.length()) if (r.optString(i) != rol) roles.put(r.optString(i))
            }
            obj.put("roles", roles)
            manifest.writeText(obj.toString(2))
            true
        } catch (e: Exception) { false }
    }

    fun rutaModeloActivo(): File? {
        val id = prefs.getString("modelo_activo", null) ?: return null
        val d = File(dir, id)
        return d.listFiles { f -> f.name.endsWith(".gguf") }?.firstOrNull()
    }

    fun contextoActivo(): Int = contextoDe(rutaModeloActivo())

    fun contextoDe(archivo: File?): Int {
        if (archivo == null) return 4096
        val manifest = File(archivo.parentFile, "manifest.json")
        if (!manifest.exists()) return 4096
        return try { JSONObject(manifest.readText()).optInt("contexto", 4096) } catch (e: Exception) { 4096 }
    }

    fun idDe(archivo: File): String = archivo.parentFile?.name ?: archivo.name

    fun nombreDe(id: String): String {
        val manifest = File(File(dir, id), "manifest.json")
        return try {
            JSONObject(manifest.readText()).optString("nombre", id)
        } catch (e: Exception) { id }
    }

    /** Primer modelo cuyo manifest tiene el rol pedido; null si ninguno. */
    fun modeloConRol(rol: String): File? {
        dir.listFiles { f -> f.isDirectory }?.sortedBy { it.name }?.forEach { d ->
            val manifest = File(d, "manifest.json")
            val roles = try { JSONObject(manifest.readText()).optJSONArray("roles") } catch (e: Exception) { null }
            if (roles != null) {
                for (i in 0 until roles.length()) if (roles.optString(i) == rol) {
                    return d.listFiles { f -> f.name.endsWith(".gguf") }?.firstOrNull()
                }
            }
        }
        return null
    }
}
