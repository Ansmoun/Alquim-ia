package com.spes.ia

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Arranca MainActivity en la JVM (Robolectric): reproduce el crash de onCreate
 * que solo aparecía en el teléfono (TtsManager en el arranque).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BootTest {

    @Test
    fun actividadArrancaSinCrash() {
        val controller = Robolectric.buildActivity(MainActivity::class.java)
        controller.setup()
        val actividad = controller.get()
        assertNotNull(actividad.window)
        controller.pause().stop().destroy()
    }

    @Test
    fun puenteRespondeJsonValido() {
        val controller = Robolectric.buildActivity(MainActivity::class.java)
        controller.setup()
        val actividad = controller.get()
        val puente = actividad.Bridge()

        assertEquals("sin_modelo", puente.engineStatus())

        val modelos = JSONArray(puente.listModels())
        assertEquals(0, modelos.length())

        JSONArray(puente.ttsListar())

        assertTrue(puente.leerReglas().isNotEmpty())
        JSONArray(puente.ruleTrigger("emocion", "feliz"))

        puente.ttsHablar("prueba")
        puente.ttsParar()
        puente.sttIniciar()
        puente.sttParar()

        controller.pause().stop().destroy()
    }

    @Test
    fun configTieneValoresPorDefecto() {
        val controller = Robolectric.buildActivity(MainActivity::class.java)
        controller.setup()
        val puente = controller.get().Bridge()

        val config = org.json.JSONObject(puente.getConfig())
        assertTrue(config.getString("systemPrompt").contains("Aria"))
        assertTrue(config.getInt("maxTokens") >= 256)
        assertTrue(config.getDouble("temperature") in 0.0..2.0)
        assertEquals(MainActivity.PUERTO_SERVIDOR, config.getInt("puerto"))

        controller.pause().stop().destroy()
    }

    @Test
    fun configSeGuardaYSeLee() {
        val controller = Robolectric.buildActivity(MainActivity::class.java)
        controller.setup()
        val puente = controller.get().Bridge()

        val nueva = org.json.JSONObject(puente.getConfig())
        nueva.put("systemPrompt", "Eres Rex, un asistente seco.")
        nueva.put("maxTokens", 300)
        assertTrue(puente.guardarConfig(nueva.toString()))

        val leida = org.json.JSONObject(puente.getConfig())
        assertEquals("Eres Rex, un asistente seco.", leida.getString("systemPrompt"))
        assertEquals(300, leida.getInt("maxTokens"))

        controller.pause().stop().destroy()
    }

    @Test
    fun versionYDiagnostico() {
        val controller = Robolectric.buildActivity(MainActivity::class.java)
        controller.setup()
        val puente = controller.get().Bridge()

        assertEquals(MainActivity.VERSION_PUENTE, puente.version())

        val diag = org.json.JSONObject(puente.diagnostico())
        assertEquals(MainActivity.VERSION_PUENTE, diag.getString("puente"))
        assertTrue(diag.has("estado"))
        assertTrue(diag.has("logs"))
        assertTrue(diag.has("servidor_vivo"))
        assertTrue(diag.getJSONArray("logs").length() > 0)

        controller.pause().stop().destroy()
    }

    @Test
    fun sinModeloNoArrancaServidor() {
        val controller = Robolectric.buildActivity(MainActivity::class.java)
        controller.setup()
        val actividad = controller.get()

        var estadoFinal: String? = null
        actividad.cargarModeloActivo { estadoFinal = it }
        val limite = System.currentTimeMillis() + 10000
        while (estadoFinal == null && System.currentTimeMillis() < limite) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(50)
        }

        assertEquals("sin_modelo", estadoFinal)
        assertFalse(actividad.Bridge().engineStatus() == "listo")

        controller.pause().stop().destroy()
    }
}
