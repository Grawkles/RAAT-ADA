package com.agricola.hojas

import android.util.Base64
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Dónde está cada cosa en la foto completa (primera pasada de la IA). */
data class Ubicacion(
    val cultivo: String,
    val celda: String,
    val tipoHoja: String,
    val giro: Int,                          // grados (sentido horario) para dejar la hoja derecha
    val bloques: List<Pair<Int, Int>>,      // y1..y2 (0-1000) aproximados de las fechas pedidas
)

/** Lectura de la hoja con un modelo de visión de Groq. */
class Groq(private val apiKey: String, private val modelo: String) {

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(150, TimeUnit.SECONDS)
        .build()

    class ErrorGroq(val codigo: Int, msg: String) : Exception(msg)

    /** Avisa a la pantalla cuando hay que esperar por el límite de uso de Groq. */
    var alEsperar: (Int) -> Unit = {}

    private fun imagen(b: ByteArray) = JSONObject().put("type", "image_url")
        .put("image_url", JSONObject().put("url", "data:image/jpeg;base64," + Base64.encodeToString(b, Base64.NO_WRAP)))

    /** Una consulta con texto + imágenes; devuelve el JSON que respondió la IA. */
    private fun pedir(texto: String, imagenes: List<ByteArray>): JSONObject {
        val contenido = JSONArray().put(JSONObject().put("type", "text").put("text", texto))
        imagenes.forEach { contenido.put(imagen(it)) }
        val cuerpo = JSONObject()
            .put("model", modelo)
            .put("temperature", 0)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", contenido)))
        val respuesta = try {
            llamar(JSONObject(cuerpo.toString()).put("response_format", JSONObject().put("type", "json_object")))
        } catch (e: ErrorGroq) {
            // Algunos modelos no aceptan modo JSON con imágenes: se reintenta sin él.
            if (e.codigo == 400) llamar(cuerpo) else throw e
        }
        var t = respuesta.replace(Regex("""<think>[\s\S]*?</think>"""), "").trim()
        val ini = t.indexOf('{')
        val fin = t.lastIndexOf('}')
        if (ini < 0 || fin <= ini) throw Exception("La IA no devolvió datos legibles")
        t = t.substring(ini, fin + 1)
        return JSONObject(t)
    }

    /** Pasada 1: encabezado, orientación y zona aproximada de las fechas pedidas. */
    fun ubicar(jpegHoja: ByteArray, dias: List<LocalDate>): Ubicacion {
        val o = pedir(promptUbicar(dias), listOf(jpegHoja))
        val b = o.optJSONArray("bloques") ?: JSONArray()
        return Ubicacion(
            cultivo = o.optString("cultivo").trim(),
            celda = o.optString("celda").trim(),
            tipoHoja = o.optString("tipo_hoja"),
            giro = when (o.optInt("giro", 0)) { 90 -> 90; 180 -> 180; 270 -> 270; else -> 0 },
            bloques = (0 until b.length()).mapNotNull {
                val x = b.optJSONObject(it) ?: return@mapNotNull null
                val y1 = x.optInt("y1", -1); val y2 = x.optInt("y2", -1)
                if (y1 in 0..1000 && y2 in 0..1000 && y2 > y1) y1 to y2 else null
            },
        )
    }

    /** Pasada 2: lee todas las fechas completas que se ven en una franja fina de la tabla. */
    fun leerFranja(jpegFranja: ByteArray, tipoHoja: String, ejemplos: String): List<LecturaFecha> {
        val o = pedir(promptFranja(tipoHoja) + extraEjemplos(ejemplos), listOf(jpegFranja))
        return fechasDe(o)
    }

    /** Modo manual: el operario marcó los renglones (recorte + hoja completa). */
    fun leerHoja(jpegHoja: ByteArray, jpegRecorte: ByteArray, dias: List<LocalDate>, ejemplos: String = ""): LecturaHoja {
        val o = pedir(promptManual(dias) + extraEjemplos(ejemplos), listOf(jpegRecorte, jpegHoja))
        return LecturaHoja(
            celda = o.optString("celda").trim(),
            cultivo = o.optString("cultivo").trim(),
            tipoHoja = o.optString("tipo_hoja"),
            fechas = fechasDe(o),
            notas = o.optString("notas"),
        )
    }

    private fun llamar(cuerpo: JSONObject): String {
        // El plan gratuito de Groq limita los tokens por minuto: si se llega al
        // límite, se espera lo que Groq indique y se reintenta.
        repeat(5) {
            try {
                return llamarUnaVez(cuerpo)
            } catch (e: ErrorGroq) {
                if (e.codigo != 429) throw e
                val m = Regex("""in (?:(\d+)m)?([0-9.]+)s""").find(e.message ?: "")
                val seg = (m?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0) * 60 + (m?.groupValues?.get(2)?.toDoubleOrNull() ?: 20.0)
                if (seg > 300) throw Exception("Se acabó el uso diario de la IA de Groq. Intenta más tarde.")
                alEsperar(seg.toInt() + 1)
                Thread.sleep(((seg + 1) * 1000).toLong())
            }
        }
        return llamarUnaVez(cuerpo)
    }

    private fun llamarUnaVez(cuerpo: JSONObject): String {
        val req = Request.Builder()
            .url("https://api.groq.com/openai/v1/chat/completions")
            .header("Authorization", "Bearer $apiKey")
            .post(cuerpo.toString().toRequestBody("application/json".toMediaType()))
            .build()
        http.newCall(req).execute().use { r ->
            val s = r.body?.string() ?: ""
            if (!r.isSuccessful) {
                val msg = runCatching { JSONObject(s).getJSONObject("error").getString("message") }.getOrNull() ?: s.take(300)
                throw ErrorGroq(r.code, "Groq respondió ${r.code}: $msg")
            }
            return JSONObject(s).getJSONArray("choices").getJSONObject(0)
                .getJSONObject("message").getString("content")
        }
    }

    companion object {
        private fun dm(d: LocalDate) = "%02d-%02d".format(d.dayOfMonth, d.monthValue)
        private fun diaSemana(d: LocalDate) = d.dayOfWeek.getDisplayName(TextStyle.FULL, Locale("es", "CO"))
        fun listaFechas(dias: List<LocalDate>) = dias.joinToString(", ") { "${dm(it)} (${diaSemana(it)})" }

        private fun extraEjemplos(e: String) =
            if (e.isBlank()) "" else "\n\nCorrecciones que el operario hizo antes en lecturas tuyas (aprende de ellas): $e"

        private const val COLUMNAS_MANEJO =
            "Fecha | Aire | C.S | C.M | C.I | Humedad relativa | Riego Programado | Riego Día | Riego Total | Cosecha Día | Cosecha Total | Observaciones"
        private const val COLUMNAS_INCUBACION = "Día | Fecha | C.S | C.M | C.I | Observaciones"

        private const val REGLAS = """
- En la columna Fecha, cada fecha (dd-mm, dd.mm o dd/mm/aa) va arriba de su bloque y el día de la semana (lunes, martes...) abajo, en el MISMO bloque: el día de la semana NO es una fecha nueva.
- Cada bloque tiene TRES sub-renglones finos: ARRIBA = mañana, MEDIO = mediodía (casi siempre guiones: ignóralo), ABAJO = tarde (a la altura del día de la semana). A veces solo tiene datos el de arriba.
- Ubica cada número por las líneas verticales de la tabla, no por el orden en que aparecen. La columna Aire casi siempre tiene solo un guion: si un renglón tiene solo tres temperaturas, son C.S, C.M y C.I (Aire queda "").
- Copia el número COMPLETO de cada casilla tal cual ("293" si no tiene punto, "28.7" si lo tiene). Guion o vacío = "".
- "riego" = SOLO la columna "Día" de Riegos (la del medio), no "Programado" ni "Total". "hr" = humedad relativa sin %.
- En hojas de incubación no hay Aire, Humedad ni Riegos: deja "aire", "hr" y "riego" en "".
- Temperaturas de champiñón entre 10 y 40 °C. El "1" manuscrito suele parecer "7": "79.8" casi siempre es "19.8". Corrige así y pon el campo en "dudosos". Igual con 4/9, 0/6, 3/5 y 2/7.
- "observaciones": texto de Observaciones de esa fecha."""

        private const val JSON_FECHAS =
            """"fechas":[{"fecha":"dd-mm","dia_semana":"","manana":{"aire":"","cs":"","cm":"","ci":"","hr":"","riego":"","dudosos":[]},"tarde":{"aire":"","cs":"","cm":"","ci":"","hr":"","riego":"","dudosos":[]},"observaciones":""}]"""

        fun promptUbicar(dias: List<LocalDate>) = """
Foto de una hoja manuscrita de control de un cultivo de champiñón. Puede estar girada.
1) "giro": cuántos grados hay que girar la foto en el sentido del reloj para que el texto impreso del encabezado se lea derecho (0, 90, 180 o 270).
2) Encabezado: "cultivo" = número manuscrito junto a "Cultivo #" (4 dígitos que empiezan por 16; NO es el "Compost #" de 3 dígitos). "celda" = junto a "Celda #" o "Incubadora #": número del 1 al 10 + letra N o V. "tipo_hoja" = "manejo" (tiene Aire, Humedad, Riegos, Cosecha) o "incubacion" (solo C.S, C.M, C.I y Observaciones).
3) Si giro es 0, busca en la columna Fecha estas fechas: ${listaFechas(dias)}. Para cada una da la posición vertical aproximada de su bloque de renglones (desde la fecha hasta su día de la semana) en coordenadas relativas 0-1000 de esta imagen (0 = arriba, 1000 = abajo). Si giro no es 0, deja "bloques" vacío.
Responde SOLO JSON: {"giro":0,"cultivo":"","celda":"","tipo_hoja":"","bloques":[{"fecha":"dd-mm","y1":0,"y2":0}]}
""".trim()

        fun promptFranja(tipoHoja: String) = """
Este es un recorte horizontal de una tabla manuscrita de control de un cultivo de champiñón. Columnas de izquierda a derecha: ${if (tipoHoja.contains("incub", true)) COLUMNAS_INCUBACION else COLUMNAS_MANEJO}.
Lee TODAS las fechas cuyo bloque se vea COMPLETO en el recorte, con su etiqueta de fecha visible. Ignora bloques cortados por el borde de arriba o de abajo.
$REGLAS
Responde SOLO JSON: {$JSON_FECHAS}
""".trim()

        fun promptManual(dias: List<LocalDate>) = """
Te doy DOS imágenes de la misma hoja manuscrita de control de un cultivo de champiñón:
- IMAGEN 1: un recorte ampliado con los renglones a registrar. Todos los números y fechas salen SOLO de la IMAGEN 1.
- IMAGEN 2: la hoja completa. Úsala SOLO para el encabezado; NO leas renglones de ella.
Encabezado (imagen 2): "cultivo" = número manuscrito junto a "Cultivo #" (4 dígitos que empiezan por 16; NO es el "Compost #"). "celda" = junto a "Celda #" o "Incubadora #": número del 1 al 10 + letra N o V. "tipo_hoja" = "manejo" o "incubacion".
Fechas que interesan: ${listaFechas(dias)}.
$REGLAS
Responde SOLO JSON: {"cultivo":"","celda":"","tipo_hoja":"",$JSON_FECHAS,"notas":""}
""".trim()

        fun fechasDe(o: JSONObject): List<LecturaFecha> {
            val fechas = o.optJSONArray("fechas") ?: JSONArray()
            return (0 until fechas.length()).mapNotNull {
                val f = fechas.optJSONObject(it) ?: return@mapNotNull null
                LecturaFecha(
                    fecha = f.optString("fecha"),
                    manana = turno(f.optJSONObject("manana")),
                    tarde = turno(f.optJSONObject("tarde")),
                    observaciones = f.optString("observaciones").trim(),
                )
            }
        }

        private fun turno(o: JSONObject?): LecturaTurno {
            if (o == null) return LecturaTurno()
            val dud = o.optJSONArray("dudosos")
            val v = CAMPOS.associateWith { normalizar(it, o.optString(it)) }.toMutableMap()
            val dudosos = (if (dud == null) emptySet() else (0 until dud.length()).map { dud.optString(it) }.toSet()).toMutableSet()
            // Corrimiento de columnas: si la IA llenó Aire, C.S y C.M pero dejó C.I vacío,
            // casi seguro leyó C.S/C.M/C.I corridos una columna (Aire suele ir con guion).
            if (v["ci"].isNullOrBlank() && !v["aire"].isNullOrBlank() && !v["cs"].isNullOrBlank() && !v["cm"].isNullOrBlank()) {
                v["ci"] = v["cm"]!!; v["cm"] = v["cs"]!!; v["cs"] = v["aire"]!!; v["aire"] = ""
                dudosos.addAll(listOf("cs", "cm", "ci"))
            }
            // "1" manuscrito leído como "7": 79.8 -> 19.8 (en champiñón no hay 70 °C).
            for (c in CAMPOS_TEMP) {
                val n = v[c]?.toDoubleOrNull() ?: continue
                if (n >= 70 && n < 80) { v[c] = "1" + v[c]!!.substring(1); dudosos.add(c) }
            }
            return LecturaTurno(valores = v, dudosos = dudosos)
        }
    }
}
