package com.spes.ia.rules

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class RuleEngine(context: Context) {

    private val file = File(context.filesDir, "reglas.json")

    private val reglasPorDefecto = JSONArray().put(
        JSONObject()
            .put("id", "saludo-feliz")
            .put("cuando", JSONObject().put("emocion", "happy"))
            .put("entonces", JSONObject().put("anim", "saludo"))
    ).put(
        JSONObject()
            .put("id", "tristeza-suave")
            .put("cuando", JSONObject().put("emocion", "sad"))
            .put("entonces", JSONObject().put("voz_pitch", 0.95))
    )

    init {
        if (!file.exists()) file.writeText(reglasPorDefecto.toString(2))
    }

    fun leer(): String = try { file.readText() } catch (e: Exception) { reglasPorDefecto.toString() }

    fun escribir(json: String): Boolean = try {
        JSONArray(json)
        file.writeText(json)
        true
    } catch (e: Exception) { false }

    fun evaluar(tipo: String, valor: String): String {
        val acciones = JSONArray()
        try {
            val reglas = JSONArray(file.readText())
            for (i in 0 until reglas.length()) {
                val r = reglas.getJSONObject(i)
                val cuando = r.optJSONObject("cuando") ?: continue
                if (cuando.optString(tipo) == valor) {
                    r.optJSONObject("entonces")?.let { acciones.put(it) }
                }
            }
        } catch (e: Exception) { }
        return acciones.toString()
    }
}
