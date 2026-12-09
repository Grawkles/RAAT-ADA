package com.agricola.hojas

import android.util.Base64
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.util.concurrent.TimeUnit

/**
 * Lectura de la hoja con Gemini (Google). Es un modelo de visión fuerte: lee la
 * hoja completa en una sola consulta, sin recortes.
 */
class Gemini(private val apiKey: String, private val modelo: String) {

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .build()

    /** Avisa a la pantalla cuando hay que esperar por el límite de uso. */
    var alEsperar: (Int) -> Unit = {}

    fun leerHoja(jpeg: ByteArray, dias: List<LocalDate>, ejemplos: String): LecturaHoja =
        consultar(prompt(dias), listOf(jpeg), ejemplos)

    /** Renglones marcados a mano: primero el recorte (números) y después la hoja (encabezado). */
    fun leerRecorte(jpegRecorte: ByteArray, jpegHoja: ByteArray, dias: List<LocalDate>, ejemplos: String): LecturaHoja =
        consultar(Groq.promptManual(dias), listOf(jpegRecorte, jpegHoja), ejemplos)

    private fun consultar(prompt: String, imagenes: List<ByteArray>, ejemplos: String): LecturaHoja {
        val texto = prompt + if (ejemplos.isBlank()) "" else
            "\n\nCorrecciones que el operario hizo antes en lecturas tuyas (aprende de ellas): $ejemplos"
        val partes = JSONArray().put(JSONObject().put("text", texto))
        imagenes.forEach {
            partes.put(JSONObject().put("inline_data", JSONObject()
                .put("mime_type", "image/jpeg")
                .put("data", Base64.encodeToString(it, Base64.NO_WRAP))))
        }
        val cuerpo = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", partes)))
            .put("generationConfig", JSONObject().put("temperature", 0).put("responseMimeType", "application/json"))
        val respuesta = llamar(cuerpo)
        val ini = respuesta.indexOf('{'); val fin = respuesta.lastIndexOf('}')
        if (ini < 0 || fin <= ini) throw Exception("La IA no devolvió datos legibles")
        val o = JSONObject(respuesta.substring(ini, fin + 1))
        return LecturaHoja(
            celda = o.optString("celda").trim(),
            cultivo = o.optString("cultivo").trim(),
            tipoHoja = o.optString("tipo_hoja"),
            fechas = Groq.fechasDe(o),
            notas = o.optString("notas"),
        )
    }

    /** Modelos a usar en orden: si uno está saturado (503) o no existe (404), se pasa al siguiente. */
    private val modelos = listOf(modelo, "gemini-3.8-flash", "gemini-3.5-flash", "gemini-flash-latest").filter { it.isNotBlank() }.distinct()

    private fun llamar(cuerpo: JSONObject): String {
        var ultimo: Exception? = null
        for (mod in modelos) {
            try {
                return llamarModelo(mod, cuerpo)
            } catch (e: ModeloNoDisponible) {
                ultimo = e
                alEsperar(0)
            }
        }
        throw Exception("Los modelos de Gemini están saturados en este momento. Intenta de nuevo en unos minutos.", ultimo)
    }

    private class ModeloNoDisponible(msg: String) : Exception(msg)

    private fun llamarModelo(modelo: String, cuerpo: JSONObject): String {
        repeat(3) { intento ->
            val req = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/models/$modelo:generateContent")
                .header("x-goog-api-key", apiKey)
                .post(cuerpo.toString().toRequestBody("application/json".toMediaType()))
                .build()
            http.newCall(req).execute().use { r ->
                val s = r.body?.string() ?: ""
                if (r.isSuccessful) {
                    val partes = JSONObject(s).getJSONArray("candidates").getJSONObject(0)
                        .getJSONObject("content").getJSONArray("parts")
                    return (0 until partes.length()).joinToString("") { partes.getJSONObject(it).optString("text") }
                }
                val msg = runCatching { JSONObject(s).getJSONObject("error").getString("message") }.getOrNull() ?: s.take(300)
                when {
                    r.code == 404 -> throw ModeloNoDisponible(msg)
                    // 429 = límite de uso; 503 = modelo saturado: se espera un poco y se reintenta.
                    (r.code == 429 || r.code == 503) && intento < 2 -> {
                        val seg = 10 * (intento + 1)
                        alEsperar(seg)
                        Thread.sleep(seg * 1000L)
                    }
                    r.code == 503 -> throw ModeloNoDisponible(msg)
                    else -> throw Exception("Gemini respondió ${r.code}: $msg")
                }
            }
        }
        throw ModeloNoDisponible("Gemini no respondió")
    }

    companion object {
        fun prompt(dias: List<LocalDate>) = """
Foto de una hoja manuscrita de control "Manejo de Salas" de un cultivo de champiñón. Puede estar girada.

ENCABEZADO
- "cultivo": número manuscrito junto a "Cultivo #" (arriba a la izquierda, junto al logo). 4 dígitos que empiezan por 16. NO es el "Compost #" (3 dígitos).
- "celda": junto a "Celda #" o "Incubadora #": número del 1 al 10 + letra N o V (ej. "6N", "7V", "10N").
- "tipo_hoja": "manejo" (columnas Fecha | Aire | C.S | C.M | C.I | Humedad relativa | Riegos: Programado, Día, Total | Cosecha | Observaciones) o "incubacion" (Fecha | C.S | C.M | C.I | Observaciones).

LEE SOLO ESTAS FECHAS: ${Groq.listaFechas(dias)}
- En la columna Fecha, cada fecha (dd-mm, dd.mm o dd/mm/aa) va arriba de su bloque y el día de la semana abajo, en el MISMO bloque.
- Cada bloque tiene TRES sub-renglones finos: ARRIBA = mañana, MEDIO = mediodía (casi siempre guiones: ignóralo), ABAJO = tarde.
- Ubica cada número por las líneas de la tabla. La columna Aire casi siempre tiene solo un guion: si un renglón tiene solo tres temperaturas, son C.S, C.M y C.I.
- Copia el número completo tal cual ("293" si no tiene punto, "28.7" si lo tiene). Guion o vacío = "".
- "riego" = SOLO la columna "Día" de Riegos (la del medio), no "Programado" ni "Total". "hr" = humedad relativa sin %.
- En hojas de incubación deja "aire", "hr" y "riego" en "".
- Temperaturas de champiñón entre 10 y 40 °C. El "1" manuscrito suele parecer "7": "79.8" casi siempre es "19.8". Corrige así y pon el campo en "dudosos". Si no estás seguro de un número, ponlo en "dudosos".
- "observaciones": texto de Observaciones de esa fecha.

Responde SOLO JSON:
{"cultivo":"","celda":"","tipo_hoja":"","fechas":[{"fecha":"dd-mm","manana":{"aire":"","cs":"","cm":"","ci":"","hr":"","riego":"","dudosos":[]},"tarde":{"aire":"","cs":"","cm":"","ci":"","hr":"","riego":"","dudosos":[]},"observaciones":""}],"notas":""}
""".trim()
    }
}
