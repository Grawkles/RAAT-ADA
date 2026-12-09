package com.agricola.hojas

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.util.concurrent.TimeUnit

/**
 * Envíos asíncronos: lo revisado se guarda primero en la tablet (cola) y se manda
 * a SIIADA cuando hay conexión. Si se cae internet no se pierde nada: WorkManager
 * lo reintenta solo cuando vuelve la red, aunque la app esté cerrada.
 */
object Envios {

    const val PENDIENTE = "PENDIENTE"
    const val ENVIADO = "ENVIADO"
    const val ERROR = "ERROR"

    /** Deja programado el envío de lo pendiente para cuando haya red. */
    fun programar(ctx: Context) {
        val req = OneTimeWorkRequestBuilder<EnviosWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(ctx).enqueueUniqueWork("raat_envios", ExistingWorkPolicy.APPEND_OR_REPLACE, req)
    }

    /** Manda un paquete guardado. Usa SOLO las mismas direcciones que la pantalla "Hoy" de SIIADA. */
    fun enviarPaquete(c: Siiada, p: JSONObject, anotar: (String) -> Unit = {}) {
        val so = p.getJSONObject("sala")
        val s = SalaActiva(so.getString("idn"), so.getString("cultivo"), so.getString("ubicacion"), so.getString("nombreSala"), so.optString("bolsas"))
        val dias = p.getJSONArray("dias")
        for (i in 0 until dias.length()) {
            val d = dias.getJSONObject(i)
            val fecha = LocalDate.parse(d.getString("fecha"))
            val turnos = d.getJSONArray("turnos")
            val comentario = if (d.isNull("comentario")) null else d.getString("comentario")
            val reiniciar = d.getBoolean("reiniciar")
            val cambiaReinicio = d.getBoolean("cambiaReinicio")
            val riegoAmPaquete = d.optString("riegoAm").trim()
            val riegoPmPaquete = d.optString("riegoPm").trim()
            if (turnos.length() == 0 && comentario == null && !cambiaReinicio && riegoAmPaquete.isBlank() && riegoPmPaquete.isBlank()) continue
            // Se lee SIIADA justo antes de escribir, para no borrar lo que ya tenga.
            val actual = c.leerDia(s, fecha)

            // 1) Temperaturas: siempre los 5 valores del turno (si la hoja no trae uno, se conserva el de SIIADA).
            var riegoAm = ""; var riegoPm = ""
            for (j in 0 until turnos.length()) {
                val t = turnos.getJSONObject(j)
                val opc = t.getInt("opc")
                val v = t.getJSONObject("valores")
                val previo = actual.turnos[opc] ?: emptyMap()
                val valores = listOf("aire", "cs", "cm", "ci", "hr").associateWith { k -> v.optString(k).trim().ifBlank { previo[k] ?: "" } }
                c.guardarTemperatura(s, fecha, opc, actual.horas[opc] ?: "", valores)
                if (opc == 1) riegoAm = v.optString("riego").trim() else riegoPm = v.optString("riego").trim()
                anotar("✓ ${t.optString("titulo")}: temperaturas")
            }

            // 2) Riego R2 (y R1 calculado), igual que la pantalla "Hoy". Mañana y tarde se
            //    analizan siempre; si una franja no trae riego, se conserva lo que tenga SIIADA.
            // Paquetes nuevos traen el riego elegido por el operario; los viejos lo traían en las filas.
            val nuevoFormato = d.has("riegoAm")
            val am = (if (nuevoFormato) riegoAmPaquete else riegoAm).ifBlank { actual.r2Am }
            val pm = (if (nuevoFormato) riegoPmPaquete else riegoPm).ifBlank { actual.r2Pm }
            if (am != actual.r2Am || pm != actual.r2Pm || cambiaReinicio) {
                var idr = c.idrDelDia(s, fecha)
                c.guardarRiego(s, fecha, 2, am, pm, reiniciar, actual.producto, idr)
                idr = c.idrDelDia(s, fecha)
                val naa = actual.naa.ifBlank { s.bolsas }
                c.guardarRiego(s, fecha, 1, Siiada.calcularR1(am, naa), Siiada.calcularR1(pm, naa), reiniciar, actual.producto, idr)
                anotar("✓ ${d.optString("nombre")}: riego")
            }

            // 3) Comentario del día.
            if (comentario != null) {
                c.guardarComentario(s, fecha, comentario)
                anotar("✓ ${d.optString("nombre")}: comentario")
            }
        }
    }

    /** ¿El error es de conexión (se puede reintentar) o de otra cosa? */
    fun esDeRed(e: Throwable): Boolean =
        e is java.io.IOException || e.cause is java.io.IOException
}

/** Trabajo en segundo plano que vacía la cola de envíos cuando hay red. */
class EnviosWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val mem = Memoria.de(applicationContext)
        val pendientes = mem.pendientes()
        if (pendientes.isEmpty()) return Result.success()
        val prefs = applicationContext.getSharedPreferences("config", Context.MODE_PRIVATE)
        val c = Siiada(prefs.getString("servidor", "http://192.168.0.150") ?: "")
        try {
            c.login(prefs.getString("usuario", "") ?: "", prefs.getString("clave", "") ?: "")
        } catch (e: Exception) {
            pendientes.forEach { mem.actualizarEnvio(it.getString("id"), Envios.PENDIENTE, "Sin conexión con SIIADA: ${e.message}") }
            return Result.retry()
        }
        var quedan = false
        for (p in pendientes) {
            val id = p.getString("id")
            try {
                Envios.enviarPaquete(c, p)
                mem.actualizarEnvio(id, Envios.ENVIADO, "")
            } catch (e: Exception) {
                val intentos = p.optInt("intentos") + 1
                // Si no es un problema de red y ya se intentó muchas veces, queda como error.
                val estado = if (!Envios.esDeRed(e) && intentos >= 8) Envios.ERROR else Envios.PENDIENTE
                mem.actualizarEnvio(id, estado, e.message ?: e.toString(), intentos)
                if (estado == Envios.PENDIENTE) quedan = true
            }
        }
        return if (quedan) Result.retry() else Result.success()
    }
}
