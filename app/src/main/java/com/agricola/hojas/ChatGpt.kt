package com.agricola.hojas

import org.json.JSONObject
import java.time.LocalDate

/**
 * Flujo con ChatGPT: el operario le manda la foto de la hoja a ChatGPT junto con
 * este prompt maestro, copia la respuesta (JSON) y la pega en RAAT.
 */
object ChatGpt {

    val promptMaestro = """
Eres un experto leyendo hojas manuscritas de control "Manejo de Salas" de un cultivo de champiñón. Te envío UNA O VARIAS fotos, una hoja por foto (pueden estar giradas). Lee cada hoja por separado.

1) ENCABEZADO
- "cultivo": el número manuscrito junto a "Cultivo #" (arriba a la izquierda, junto al logo). Son 4 dígitos que empiezan por 16. NO es el "Compost #" (3 dígitos).
- "celda": lo escrito junto a "Celda #" o "Incubadora #": un número del 1 al 10 seguido de N (nueva) o V (vieja). Ejemplos: "6N", "7V", "10N".
- "tipo_hoja": "manejo" si tiene columnas Aire, C.S, C.M, C.I, Humedad relativa, Riegos (Programado, Día, Total), Cosecha y Observaciones; "incubacion" si solo tiene C.S, C.M, C.I y Observaciones.

2) TABLA
- Cada fecha ocupa un bloque de TRES sub-renglones finos: ARRIBA = mañana, MEDIO = mediodía (casi siempre guiones: ignóralo), ABAJO = tarde.
- La fecha (dd-mm o dd/mm/aa) va arriba del bloque y el día de la semana (lunes, martes...) debajo, en el MISMO bloque. El día de la semana no es una fecha nueva.
- Ubica cada número por las líneas de la tabla. La columna Aire casi siempre tiene solo un guion: si un renglón tiene solo tres temperaturas, son C.S, C.M y C.I y "aire" queda vacío.
- Escribe los números con punto decimal: si está escrito "293" sin punto, es "29.3". Guion o casilla vacía = "".
- "riego" = SOLO el número de la columna "Día" de Riegos (la del medio), no "Programado" ni "Total".
- "hr" = humedad relativa sin el signo %.
- En hojas de incubación deja "aire", "hr" y "riego" en "".
- Las temperaturas de champiñón están entre 10 y 40 °C. El "1" manuscrito parece un "7": "79.8" casi siempre es "19.8". Si dudas de un número, pon el nombre del campo en "dudosos".
- "observaciones": el texto de Observaciones de esa fecha.

3) QUÉ DEVOLVER
Para cada hoja incluye TODAS las fechas que tengan algún dato escrito. Revisa dos veces que cada número quede en su fecha, en su turno (mañana o tarde) y en su columna.
Responde ÚNICAMENTE con este JSON, dentro de un solo bloque de código, sin ningún texto antes ni después. En "hojas" va un elemento por cada foto, en el mismo orden:

{"hojas":[{"cultivo":"","celda":"","tipo_hoja":"","fechas":[{"fecha":"dd-mm","manana":{"aire":"","cs":"","cm":"","ci":"","hr":"","riego":"","dudosos":[]},"tarde":{"aire":"","cs":"","cm":"","ci":"","hr":"","riego":"","dudosos":[]},"observaciones":""}]}]}
""".trim()

    /** Lee una o varias hojas ({"hojas":[...]} o una sola hoja suelta). */
    fun leerVarias(texto: String): List<LecturaHoja> {
        val ini = texto.indexOf('{')
        val fin = texto.lastIndexOf('}')
        if (ini < 0 || fin <= ini) {
            throw Exception("Lo que pegaste no trae los datos. Copia la respuesta completa de ChatGPT (el bloque que empieza con { ).")
        }
        val o = try { JSONObject(texto.substring(ini, fin + 1)) } catch (e: Exception) {
            throw Exception("La respuesta de ChatGPT está incompleta o dañada. Vuelve a copiarla completa.")
        }
        val arr = o.optJSONArray("hojas") ?: return listOf(leer(texto))
        val hojas = (0 until arr.length()).mapNotNull { i ->
            val h = arr.optJSONObject(i) ?: return@mapNotNull null
            LecturaHoja(h.optString("celda").trim(), h.optString("cultivo").trim(), h.optString("tipo_hoja"), Groq.fechasDe(h), "")
        }.filter { it.fechas.isNotEmpty() }
        if (hojas.isEmpty()) throw Exception("La respuesta no trae ninguna hoja con datos.")
        return hojas
    }

    /** Lee lo que el operario pegó (acepta texto alrededor y bloques ```json). */
    fun leer(texto: String): LecturaHoja {
        val ini = texto.indexOf('{')
        val fin = texto.lastIndexOf('}')
        if (ini < 0 || fin <= ini) {
            throw Exception("Lo que pegaste no trae los datos. Copia la respuesta completa de ChatGPT (el bloque que empieza con { ).")
        }
        val o = try {
            JSONObject(texto.substring(ini, fin + 1))
        } catch (e: Exception) {
            throw Exception("La respuesta de ChatGPT está incompleta o dañada. Vuelve a copiarla completa.")
        }
        val l = LecturaHoja(
            celda = o.optString("celda").trim(),
            cultivo = o.optString("cultivo").trim(),
            tipoHoja = o.optString("tipo_hoja"),
            fechas = Groq.fechasDe(o),
            notas = "",
        )
        if (l.fechas.isEmpty()) throw Exception("La respuesta no trae ninguna fecha con datos.")
        return l
    }

    /** "23-11" -> fecha real (este año, o el anterior si queda en el futuro). */
    fun aFecha(texto: String, hoy: LocalDate): LocalDate? {
        val p = texto.split('-', '/', '.', ' ').filter { it.isNotBlank() }
        if (p.size < 2) return null
        val d = p[0].toIntOrNull() ?: return null
        val m = p[1].toIntOrNull() ?: return null
        val f = runCatching { LocalDate.of(hoy.year, m, d) }.getOrNull() ?: return null
        return if (f.isAfter(hoy.plusDays(1))) f.minusYears(1) else f
    }
}
