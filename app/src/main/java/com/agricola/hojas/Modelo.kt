package com.agricola.hojas

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/** Campos de un turno, en el mismo orden que la hoja y que SIIADA. */
val CAMPOS = listOf("aire", "cs", "cm", "ci", "hr", "riego")
val CAMPOS_TEMP = setOf("aire", "cs", "cm", "ci")

val ETIQUETAS = mapOf(
    "aire" to "Aire",
    "cs" to "C.S",
    "cm" to "C.M",
    "ci" to "C.I",
    "hr" to "HR %",
    "riego" to "Riego (Día)",
)

/** Lo que la IA leyó de un renglón (mañana o tarde). */
data class LecturaTurno(
    val valores: Map<String, String> = emptyMap(),
    val dudosos: Set<String> = emptySet(),
) {
    fun tieneDatos() = valores.values.any { it.isNotBlank() }
}

data class LecturaFecha(
    val fecha: String,          // tal como la devolvió la IA (dd-mm)
    val manana: LecturaTurno,
    val tarde: LecturaTurno,
    val observaciones: String,
)

data class LecturaHoja(
    val celda: String,
    val cultivo: String,
    val tipoHoja: String,
    val fechas: List<LecturaFecha>,
    val notas: String,
) {
    fun buscar(dia: LocalDate): LecturaFecha? =
        fechas.firstOrNull { coincideFecha(it.fecha, dia) }
}

/** "23-11", "23/11/26", "23/11" contra una fecha real. */
fun coincideFecha(texto: String, dia: LocalDate): Boolean {
    val partes = texto.split('-', '/', '.', ' ').filter { it.isNotBlank() }
    if (partes.size < 2) return false
    val d = partes[0].toIntOrNull() ?: return false
    val m = partes[1].toIntOrNull() ?: return false
    return d == dia.dayOfMonth && m == dia.monthValue
}

/** Sala activa según SIIADA (salas_activas.php). */
data class SalaActiva(
    val idn: String,          // nu_cultivo.idn (lo que SIIADA llama "lote")
    val cultivo: String,      // nu_cultivo.nombre, ej "1653"
    val ubicacion: String,    // id de sala (bd_mant.ubicacio)
    val nombreSala: String,   // "Sala 6", "Sala 7V"
    val bolsas: String,
)

/** "6N" -> "6", "7V" -> "7V", "Sala 10" -> "10", "10 N" -> "10". */
fun claveSala(texto: String): String {
    var t = texto.uppercase().replace("SALA", "").replace("CELDA", "")
        .replace("#", "").replace(" ", "").trim()
    if (t.endsWith("N")) t = t.dropLast(1)
    return t
}

/** Lo que SIIADA ya tiene guardado para un día (leído de vista_hoy.php). */
data class DiaSiiada(
    val idr: String,
    val naa: String,                       // divisor de R1 (bolsas)
    val turnos: Map<Int, Map<String, String>>, // opc 1/3 -> aire,cs,cm,ci,hr
    val horas: Map<Int, String>,
    val r2Am: String,
    val r2Pm: String,
    val producto: String,                  // "0" si no tiene producto
    val reiniciar: Boolean,
    val comentario: String,
) {
    fun turnoVacio(opc: Int): Boolean {
        val t = turnos[opc] ?: return true
        return listOf("cs", "cm", "ci").all { (t[it] ?: "").isBlank() }
    }
}

/**
 * Normaliza lo que se leyó de la hoja:
 *  - coma -> punto, quita % y espacios
 *  - temperaturas escritas sin punto (290) -> 29.0
 */
fun normalizar(campo: String, crudo: String): String {
    var v = crudo.trim().replace(",", ".").replace("%", "").replace(" ", "")
    if (v == "-" || v == "—" || v == "_" || v == "–") return ""
    if (campo in CAMPOS_TEMP) {
        val soloDigitos = v.all { it.isDigit() }
        if (soloDigitos && v.length == 3) {
            v = v.substring(0, 2) + "." + v.substring(2)
        }
    }
    return v
}

enum class Nivel { OK, DUDA, ALERTA, ERROR }

data class Revision(val nivel: Nivel, val motivo: String)

/** Reglas del usuario: temperatura nunca > 100; > 40 pide confirmación. */
fun revisar(campo: String, valor: String, dudoso: Boolean, anterior: String?): Revision {
    if (valor.isBlank()) return Revision(Nivel.OK, "")
    val n = valor.toDoubleOrNull() ?: return Revision(Nivel.ERROR, "No es un número")
    if (campo in CAMPOS_TEMP) {
        if (n > 100) return Revision(Nivel.ERROR, "Temperatura mayor a 100: imposible")
        if (n > 40) return Revision(Nivel.ALERTA, "Mayor a 40 °C: confirma o corrige")
        if (n < 10) return Revision(Nivel.ALERTA, "Menor a 10 °C: confirma o corrige")
        val prev = anterior?.toDoubleOrNull()
        if (prev != null && kotlin.math.abs(prev - n) >= 5) {
            return Revision(Nivel.DUDA, "El registro anterior fue $anterior y ahora dice $valor: diferencia grande, revisa")
        }
    }
    if (campo == "hr" && (n > 100 || n < 0)) return Revision(Nivel.ERROR, "Humedad fuera de 0-100")
    if (campo == "riego" && n < 0) return Revision(Nivel.ERROR, "Riego negativo")
    if (dudoso) return Revision(Nivel.DUDA, "La IA no está segura de este número")
    return Revision(Nivel.OK, "")
}

/** "29" y "29.0" son el mismo número. */
fun mismoNumero(a: String?, b: String?): Boolean {
    val x = a?.trim()?.toDoubleOrNull(); val y = b?.trim()?.toDoubleOrNull()
    return if (x != null && y != null) x == y else (a ?: "").trim() == (b ?: "").trim()
}

internal fun fechasDe(o: JSONObject): List<LecturaFecha> {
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
