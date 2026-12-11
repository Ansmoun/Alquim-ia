package com.spes.ia

import com.spes.ia.engine.LlamaEngine
import org.json.JSONArray
import org.junit.Assert.assertEquals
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
    fun reportTokenEnviaIdYPieza() {
        val recibidos = mutableListOf<Pair<String, String>>()
        LlamaEngine.escuchaTokens = { id, pieza -> recibidos.add(id to pieza) }
        try {
            LlamaEngine.reportToken("r1", " Hola")
            assertEquals(listOf("r1" to " Hola"), recibidos)
        } finally {
            LlamaEngine.escuchaTokens = null
        }
    }

    @Test
    fun reportEstadoEnviaIdYEstado() {
        val recibidos = mutableListOf<Pair<String, String>>()
        LlamaEngine.escuchaEstado = { id, estado -> recibidos.add(id to estado) }
        try {
            LlamaEngine.reportEstado("r1", "generando")
            assertEquals(listOf("r1" to "generando"), recibidos)
        } finally {
            LlamaEngine.escuchaEstado = null
        }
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
        assertTrue(diag.getJSONArray("logs").length() > 0)

        puente.cancelarChat()

        controller.pause().stop().destroy()
    }
}
