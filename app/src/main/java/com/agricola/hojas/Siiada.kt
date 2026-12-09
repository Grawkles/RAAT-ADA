package com.agricola.hojas

import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.time.LocalDate
import java.util.concurrent.TimeUnit

/**
 * Cliente del módulo Tablet de SIIADA.
 *
 * IMPORTANTE: SIIADA no se modifica. Esta app solo usa las MISMAS
 * direcciones que ya usa la pantalla "Hoy" del módulo Tablet:
 *   lectura:  login.php, salas_activas.php, vista_hoy.php, idr_hoy.php
 *   guardado: tem_guardo.php (temperaturas), riegos/guardar.php (R2 y R1),
 *             guardf.php (comentario del día)
 * y manda exactamente los mismos campos que manda esa pantalla.
 */
class Siiada(servidor: String) {

    private val base = servidor.trimEnd('/') + "/tablet"

    private val cookies = java.util.concurrent.ConcurrentHashMap<String, Cookie>()

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(false)
        .cookieJar(object : CookieJar {
            override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
                cookies.forEach { this@Siiada.cookies[it.name] = it }
            }
            override fun loadForRequest(url: HttpUrl): List<Cookie> = cookies.values.toList()
        })
        .build()

    private var usuario = ""
    private var clave = ""

    class SinSesion : Exception("La sesión de SIIADA expiró o el usuario no es válido")

    private fun post(ruta: String, campos: Map<String, String>): Pair<Int, String> {
        val form = FormBody.Builder()
        campos.forEach { (k, v) -> form.add(k, v) }
        val req = Request.Builder().url("$base/$ruta").post(form.build()).build()
        http.newCall(req).execute().use { r ->
            val cuerpo = r.body?.string() ?: ""
            val loc = r.header("Location") ?: ""
            if (r.code in 300..399 && loc.contains("login")) throw SinSesion()
            return r.code to cuerpo
        }
    }

    /** Igual que el formulario de login del módulo Tablet. */
    fun login(usuario: String, clave: String) {
        this.usuario = usuario
        this.clave = clave
        cookies.clear()
        val form = FormBody.Builder().add("usuario9", usuario).add("password", clave).build()
        val req = Request.Builder().url("$base/login.php").post(form).build()
        http.newCall(req).execute().use { r ->
            val loc = r.header("Location") ?: ""
            if (!(r.code in 300..399 && loc.contains("index"))) {
                throw Exception("Usuario o contraseña del módulo Tablet incorrectos")
            }
        }
    }

    private fun <T> conSesion(f: () -> T): T = try {
        f()
    } catch (e: SinSesion) {
        login(usuario, clave)
        f()
    }

    fun salasActivas(): List<SalaActiva> = conSesion {
        val (_, cuerpo) = post("views/mas_c/salas_activas.php", emptyMap())
        val arr = JSONArray(cuerpo.trim().ifEmpty { "[]" })
        (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            SalaActiva(
                idn = o.optString("idn"),
                cultivo = o.optString("nombre"),
                ubicacion = o.optString("ubicacion"),
                nombreSala = o.optString("nombre_u"),
                bolsas = o.optString("bolsas"),
            )
        }
    }

    /** Lee lo que SIIADA ya tiene para ese día (pantalla "Hoy", solo lectura). */
    fun leerDia(sala: SalaActiva, fecha: LocalDate): DiaSiiada = conSesion {
        val (_, html) = post(
            "views/mas_c/vista_hoy.php",
            mapOf(
                "sala" to sala.ubicacion,
                "lote" to sala.cultivo,
                "id" to sala.idn,
                "num" to "0",
                "fecha" to fecha.toString(),
            ),
        )
        if (!html.contains("hoy_wrap")) throw Exception("SIIADA no devolvió la pantalla del día")
        val turnos = mutableMapOf<Int, Map<String, String>>()
        val horas = mutableMapOf<Int, String>()
        for (opc in listOf(1, 3)) {
            turnos[opc] = mapOf(
                "cs" to valorInput(html, "hoy_cs$opc"),
                "cm" to valorInput(html, "hoy_cm$opc"),
                "ci" to valorInput(html, "hoy_ci$opc"),
                "aire" to valorInput(html, "hoy_aire$opc"),
                "hr" to valorInput(html, "hoy_hume$opc"),
            )
            horas[opc] = valorInput(html, "hoy_hora$opc")
                .ifBlank { if (opc == 1) "06:00:00" else "16:00:00" }
        }
        val conProducto = Regex("""class="hoy_con_producto"[^>]*\bchecked""").containsMatchIn(html)
        val bloqueSelect = Regex("""id="hoy_r2_producto"[\s\S]*?</select>""").find(html)?.value ?: ""
        val productoSel = Regex("""<option value="(\d+)"\s+selected""").find(bloqueSelect)?.groupValues?.get(1)
        DiaSiiada(
            idr = atributo(html, "data_idr").ifBlank { "na" },
            naa = atributo(html, "data_bolsas"),
            turnos = turnos,
            horas = horas,
            r2Am = valorInput(html, "hoy_r2_t1"),
            r2Pm = valorInput(html, "hoy_r2_t2"),
            producto = if (conProducto && productoSel != null) productoSel else "0",
            reiniciar = Regex("""id="hoy_reiniciar"[^>]*\bchecked""").containsMatchIn(html),
            comentario = desescapar(
                Regex("""<textarea id="hoy_comentario1"[^>]*>([\s\S]*?)</textarea>""")
                    .find(html)?.groupValues?.get(1) ?: ""
            ),
        )
    }

    /** tem_guardo.php: siempre se mandan los 5 valores del turno. */
    fun guardarTemperatura(sala: SalaActiva, fecha: LocalDate, opc: Int, hora: String, v: Map<String, String>) =
        conSesion {
            post(
                "views/mas_c/tem_guardo.php",
                mapOf(
                    "sala" to sala.ubicacion,
                    "lote" to sala.idn,
                    "fecha" to fecha.toString(),
                    "opc" to opc.toString(),
                    "cs" to (v["cs"] ?: ""),
                    "cm" to (v["cm"] ?: ""),
                    "ci" to (v["ci"] ?: ""),
                    "aire" to (v["aire"] ?: ""),
                    "hume_r" to (v["hr"] ?: ""),
                    "hora" to hora,
                ),
            )
        }

    fun idrDelDia(sala: SalaActiva, fecha: LocalDate): String = conSesion {
        post(
            "views/mas_c/idr_hoy.php",
            mapOf("fecha" to fecha.toString(), "lote" to sala.idn, "sala" to sala.ubicacion),
        ).second.trim().ifBlank { "na" }
    }

    /**
     * riegos/guardar.php, igual que la pantalla "Hoy":
     * opc1 = 2 es R2 (litros totales, t4/t5), opc1 = 1 es R1 (R2 / bolsas, t1/t2).
     */
    fun guardarRiego(
        sala: SalaActiva, fecha: LocalDate, opc1: Int, am: String, pm: String,
        reiniciar: Boolean, producto: String, idr: String,
    ) = conSesion {
        val c = linkedMapOf(
            "Rx0" to am, "Ry0" to pm, "Rz0" to "",
        )
        for (i in 1..6) { c["Rx$i"] = ""; c["Ry$i"] = ""; c["Rz$i"] = "" }
        c["cero"] = if (reiniciar) "1" else "0"
        for (i in 1..6) c["cero$i"] = "0"
        c["idr_a0"] = idr
        for (i in 1..6) c["idr_a$i"] = "na"
        c["sel0"] = producto
        for (i in 1..6) c["sel$i"] = "0"
        c["inter_a"] = "0,0,0,0,0,0,0"
        c["inter_b"] = "0,0,0,0,0,0,0"
        c["serf_1"] = fecha.toString()
        c["serf_5"] = sala.ubicacion
        c["serf_3"] = opc1.toString()
        c["lote"] = sala.idn
        post("views/riegos/guardar.php", c)
    }

    fun guardarComentario(sala: SalaActiva, fecha: LocalDate, texto: String) = conSesion {
        post(
            "views/mas_c/guardf.php",
            mapOf(
                "sala" to sala.ubicacion, "lote" to sala.idn,
                "texto" to texto, "texto2" to texto, "fecha" to fecha.toString(),
            ),
        )
    }

    companion object {
        fun valorInput(html: String, id: String): String {
            val tag = Regex("""<input[^>]*\bid="$id"[^>]*>""").find(html)?.value ?: return ""
            return desescapar(Regex("""\bvalue="([^"]*)"""").find(tag)?.groupValues?.get(1) ?: "").trim()
        }

        fun atributo(html: String, nombre: String): String =
            desescapar(Regex("""\b$nombre="([^"]*)"""").find(html)?.groupValues?.get(1) ?: "").trim()

        fun desescapar(s: String) = s.replace("&quot;", "\"").replace("&#039;", "'")
            .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")

        /** R1 = R2 / bolsas, mismo redondeo que vista_hoy.php (3 decimales sin ceros sobrantes). */
        fun calcularR1(r2: String, naa: String): String {
            val v = r2.trim().toDoubleOrNull() ?: return ""
            val n = naa.trim().toDoubleOrNull() ?: return ""
            if (n <= 0 || v == 0.0) return ""
            return String.format(java.util.Locale.US, "%.3f", v / n).trimEnd('0').trimEnd('.')
        }
    }
}
