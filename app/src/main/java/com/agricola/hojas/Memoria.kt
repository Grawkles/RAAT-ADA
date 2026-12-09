package com.agricola.hojas

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate

/**
 * Base de datos propia de RAAT, guardada solo en la tablet (archivo JSON
 * privado de la app). Recuerda lo que el operario corrige para no tener
 * que corregirlo otra vez:
 *  - celdas leídas mal ("5U" -> "Sala 5V")
 *  - cultivo confirmado para cada sala ("Sala 5V" -> "1654"), aunque la IA lea "1684"
 *  - números corregidos (lo que leyó la IA -> lo que era), que se le pasan a la IA como ejemplo
 */
class Memoria private constructor(context: Context) {
    companion object {
        @Volatile private var unica: Memoria? = null
        /** Una sola instancia para la app y el envío en segundo plano (no se pisan los datos). */
        fun de(ctx: Context): Memoria = unica ?: synchronized(this) { unica ?: Memoria(ctx.applicationContext).also { unica = it } }
    }

    private val archivo = File(context.filesDir, "memoria_raat.json")
    private var datos: JSONObject = runCatching { JSONObject(archivo.readText()) }.getOrElse { JSONObject() }

    private fun obj(nombre: String): JSONObject = datos.optJSONObject(nombre) ?: JSONObject().also { datos.put(nombre, it) }
    private fun lista(nombre: String): JSONArray = datos.optJSONArray(nombre) ?: JSONArray().also { datos.put(nombre, it) }
    @Synchronized private fun guardar() = runCatching { archivo.writeText(datos.toString()) }

    /** Celda tal como la leyó la IA -> nombre de sala en SIIADA elegido por el operario. */
    @Synchronized fun salaPorCelda(celdaLeida: String): String? =
        obj("celdas").optString(claveSala(celdaLeida)).ifBlank { null }

    @Synchronized fun recordarCelda(celdaLeida: String, nombreSala: String) {
        if (celdaLeida.isBlank() || claveSala(celdaLeida) == claveSala(nombreSala)) return
        obj("celdas").put(claveSala(celdaLeida), nombreSala); guardar()
    }

    /** Cultivo que la IA lee mal en una celda (ej. en 5V lee "1684" y es "1654"). */
    @Synchronized fun cultivoCorregido(celdaLeida: String, cultivoLeido: String): String? =
        obj("cultivosLeidos").optString(claveSala(celdaLeida) + "|" + cultivoLeido).ifBlank { null }

    @Synchronized fun recordarCultivoLeido(celdaLeida: String, cultivoLeido: String, correcto: String) {
        if (cultivoLeido.isBlank() || cultivoLeido == correcto) return
        obj("cultivosLeidos").put(claveSala(celdaLeida) + "|" + cultivoLeido, correcto); guardar()
    }

    /** ¿El operario ya confirmó que en esta sala está este cultivo? */
    @Synchronized fun cultivoConfirmado(nombreSala: String, cultivo: String): Boolean =
        obj("cultivos").optString(claveSala(nombreSala)) == cultivo

    @Synchronized fun confirmarCultivo(nombreSala: String, cultivo: String) {
        obj("cultivos").put(claveSala(nombreSala), cultivo); guardar()
    }

    /** Guarda un número corregido a mano (se guardan los últimos 200). */
    @Synchronized fun recordarCorreccion(nombreSala: String, campo: String, leido: String, corregido: String) {
        if (leido == corregido || corregido.isBlank()) return
        val l = lista("correcciones")
        l.put(JSONObject().put("sala", nombreSala).put("campo", campo).put("leido", leido)
            .put("corregido", corregido).put("fecha", LocalDate.now().toString()))
        while (l.length() > 200) l.remove(0)
        guardar()
    }

    @Synchronized fun totalCorrecciones() = lista("correcciones").length()

    /** Ejemplos para la IA: las últimas correcciones de números (lectura -> valor real). */
    @Synchronized fun ejemplosParaIA(max: Int = 12): String {
        val l = lista("correcciones")
        val vistos = linkedSetOf<String>()
        for (i in l.length() - 1 downTo 0) {
            val o = l.getJSONObject(i)
            if (o.optString("leido").isBlank()) continue
            vistos.add("\"${o.optString("leido")}\" era \"${o.optString("corregido")}\" (${ETIQUETAS[o.optString("campo")] ?: o.optString("campo")})")
            if (vistos.size >= max) break
        }
        return vistos.joinToString("; ")
    }

    // ---------- Histórico y cola de envíos ----------
    // Cada envío se guarda aquí ANTES de mandarlo a SIIADA, con su estado:
    // PENDIENTE (falta mandarlo, p. ej. sin internet), ENVIADO o ERROR.

    /** Guarda un paquete revisado, listo para enviar. Se guardan los últimos 500. */
    @Synchronized fun encolar(p: JSONObject) {
        val l = lista("historial")
        l.put(p.put("estado", Envios.PENDIENTE).put("cuando", java.time.LocalDateTime.now().withNano(0).toString().replace("T", " ")))
        while (l.length() > 500) {
            // nunca se borra algo pendiente de enviar
            val idx = (0 until l.length()).firstOrNull { l.getJSONObject(it).optString("estado") != Envios.PENDIENTE } ?: break
            l.remove(idx)
        }
        guardar()
    }

    @Synchronized fun pendientes(): List<JSONObject> {
        val l = lista("historial")
        return (0 until l.length()).map { l.getJSONObject(it) }.filter { it.optString("estado") == Envios.PENDIENTE && it.has("dias") }.map { JSONObject(it.toString()) }
    }

    @Synchronized fun actualizarEnvio(id: String, estado: String, error: String, intentos: Int? = null) {
        val l = lista("historial")
        for (i in 0 until l.length()) {
            val o = l.getJSONObject(i)
            if (o.optString("id") == id) {
                o.put("estado", estado).put("error", error)
                if (intentos != null) o.put("intentos", intentos)
                if (estado == Envios.ENVIADO) o.put("enviado", java.time.LocalDateTime.now().withNano(0).toString().replace("T", " "))
            }
        }
        guardar()
    }

    data class Envio(val cuando: String, val sala: String, val cultivo: String, val estado: String, val error: String, val lineas: List<String>, val enviado: String)

    /** Del más reciente al más antiguo. */
    @Synchronized fun historial(): List<Envio> {
        val l = lista("historial")
        return (l.length() - 1 downTo 0).map { i ->
            val o = l.getJSONObject(i)
            val ls = o.optJSONArray("lineas") ?: JSONArray()
            val sala = o.optJSONObject("sala")
            val estado = o.optString("estado").ifBlank { if (o.optBoolean("ok")) Envios.ENVIADO else Envios.ERROR }
            Envio(o.optString("cuando"), sala?.optString("nombreSala") ?: o.optString("sala"),
                sala?.optString("cultivo") ?: o.optString("cultivo"), estado,
                o.optString("error"), (0 until ls.length()).map { ls.optString(it) }, o.optString("enviado"))
        }
    }

    @Synchronized fun borrarTodo() { datos = JSONObject(); guardar() }
}
