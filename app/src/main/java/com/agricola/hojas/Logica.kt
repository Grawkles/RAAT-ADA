package com.agricola.hojas

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

enum class Pantalla { CONFIG, INICIO, ANALIZANDO, DIAS, MARCAR, REVISION, ENVIANDO, LISTO, ERROR, HISTORICO, SALAS }

/** Un turno (mañana o tarde) de una fecha, listo para revisar y enviar. */
class Seccion(
    val fecha: LocalDate,
    val opc: Int,                 // 1 = mañana, 3 = tarde (igual que SIIADA)
    val titulo: String,
    val yaEnSiiada: Boolean,
    val pendiente: Boolean,
    val dudosos: Set<String>,
    valoresIniciales: Map<String, String>,
    val enSiiada: Map<String, String>,
    enviarInicial: Boolean,
    val etiqueta: String = "",     // "FALTA", "NUEVO" o "CAMBIA"
) {
    /** Lo que leyó la IA, sin tocar (para aprender de las correcciones). */
    val leidos: Map<String, String> = valoresIniciales
    val valores: SnapshotStateMap<String, String> = mutableStateMapOf<String, String>().apply { putAll(valoresIniciales) }
    var enviar by mutableStateOf(enviarInicial)
    var anterior: Map<String, String> = emptyMap()

    fun revision(campo: String) = revisar(campo, valores[campo] ?: "", campo in dudosos, anterior[campo])
}

/** Estado de una sala en SIIADA para los últimos días: por fecha, (mañana registrada, tarde registrada). */
data class EstadoSala(
    val sala: SalaActiva,
    val dias: Map<LocalDate, Pair<Boolean, Boolean>>,
    val error: String = "",
    /** Lo que SIIADA devolvió para cada día (para ver el detalle). */
    val detalle: Map<LocalDate, DiaSiiada> = emptyMap(),
) {
    /** Lista legible de lo que falta, ej. "sáb 28/11 tarde". */
    fun listaFaltantes(hoy: LocalDate): List<Pair<LocalDate, Int>> = dias.entries.sortedBy { it.key }.flatMap { (f, t) ->
        listOfNotNull(if (!t.first) f to 1 else null, if (f != hoy && !t.second) f to 3 else null)
    }
    /** Al día = todos los turnos de días anteriores y la mañana de hoy registrados (la tarde de hoy aún no cuenta). */
    fun alDia(hoy: LocalDate) = error.isBlank() && dias.all { (f, t) -> if (f == hoy) t.first else t.first && t.second }
    fun faltantes(hoy: LocalDate) = dias.entries.sumOf { (f, t) -> (if (t.first) 0 else 1) + (if (f != hoy && !t.second) 1 else 0) }
}

/** Datos de un día completo: comentario, reiniciar y lo que hay en SIIADA. */
/** Un valor de riego (R2) leído en la hoja; el operario elige si es de mañana (1), tarde (3) o no se envía (0). */
class RiegoHoja(valorInicial: String, turnoInicial: Int?) {
    var valor by mutableStateOf(valorInicial)
    /** null = todavía no elegido (cuando ChatGPT puso el mismo valor en las dos franjas). */
    var turno by mutableStateOf(turnoInicial)
}

/** Datos de un día completo: observación, riegos, reiniciar y lo que hay en SIIADA. */
class DiaRevision(val fecha: LocalDate, val siiada: DiaSiiada, obsHoja: String) {
    /** Lo que SIIADA ya tiene escrito como observación (no se vuelve a mandar). */
    val obsExistente = siiada.comentario.trim()
    /** Solo lo NUEVO que se agrega a la observación. Si la hoja dice lo mismo que ya está, queda vacío. */
    var comentario by mutableStateOf(if (obsExistente.isNotBlank() && pareceIgual(obsExistente, obsHoja)) "" else obsHoja.trim())
    var reiniciar by mutableStateOf(siiada.reiniciar || obsHoja.contains("limpieza", ignoreCase = true))
    /** El operario decide si las observaciones se envían o no. */
    var enviarComentario by mutableStateOf(comentario.isNotBlank())
    fun cambiaComentario() = enviarComentario && comentario.isNotBlank()
    /** Texto completo que queda en SIIADA: lo que ya había + lo nuevo (SIIADA reemplaza el campo entero). */
    fun comentarioFinal() = if (obsExistente.isBlank()) comentario.trim() else "$obsExistente. ${comentario.trim()}"
    val limpiezaEnHoja = obsHoja.contains("limpieza", ignoreCase = true)
    val obsHoja = obsHoja

    /** Riegos leídos en la hoja para este día (cada uno con su franja elegible). */
    val riegos = mutableStateListOf<RiegoHoja>()
    /** ChatGPT puso el mismo número en mañana y tarde: hay que elegir. */
    var riegoRepetido by mutableStateOf(false)

    companion object {
        private fun palabras(t: String) = java.text.Normalizer.normalize(t.lowercase(), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "").replace(Regex("[^a-z0-9 ]"), " ").split(" ").filter { it.length > 2 }.toSet()

        /** ¿La observación de la hoja ya está (más o menos igual) en SIIADA? */
        fun pareceIgual(existente: String, hoja: String): Boolean {
            val h = palabras(hoja)
            if (h.isEmpty()) return true
            val e = palabras(existente)
            return h.count { it in e }.toDouble() / h.size >= 0.6
        }
    }
}

class Logica(app: Application) : AndroidViewModel(app) {

    private val prefs = app.getSharedPreferences("config", Context.MODE_PRIVATE)

    var servidor by mutableStateOf(prefs.getString("servidor", "http://192.168.0.150") ?: "")
    var usuario by mutableStateOf(prefs.getString("usuario", "") ?: "")
    var clave by mutableStateOf(prefs.getString("clave", "") ?: "")
    var groqKey by mutableStateOf(prefs.getString("groq", "") ?: "")
    var modelo by mutableStateOf(prefs.getString("modelo", "qwen/qwen3.8-27b") ?: "")

    var pantalla by mutableStateOf(if (configCompleta()) Pantalla.INICIO else Pantalla.CONFIG)
    var mensaje by mutableStateOf("")
    var hoy by mutableStateOf(LocalDate.now(ZoneId.of("America/Bogota")))

    /** Hoja completa, derecha (girada según EXIF y por el operario), máx. 3000 px. */
    var fotoHoja by mutableStateOf<Bitmap?>(null)
    /** Recorte de los renglones marcados (lo que se muestra en la revisión). */
    var foto by mutableStateOf<Bitmap?>(null)
    var lectura by mutableStateOf<LecturaHoja?>(null)
    var salas by mutableStateOf<List<SalaActiva>>(emptyList())
    var sala by mutableStateOf<SalaActiva?>(null)
    var avisoSala by mutableStateOf("")
    val secciones = mutableStateListOf<Seccion>()
    val dias = mutableStateListOf<DiaRevision>()
    val bitacora = mutableStateListOf<String>()

    private var siiada: Siiada? = null
    val memoria = Memoria.de(app)
    /** true si el último envío quedó guardado en la tablet esperando conexión. */
    var envioPendiente by mutableStateOf(false)

    init {
        // Si quedó algo sin enviar (p. ej. se cayó internet), se programa el envío automático.
        if (memoria.pendientes().isNotEmpty()) Envios.programar(app)
        // Se hace después de crear todo (Dispatchers.Main encola, no ejecuta en el acto).
        if (configCompleta()) viewModelScope.launch(Dispatchers.Main) { restaurarBorrador() }
    }

    fun pendientesPorEnviar() = memoria.pendientes().size
    fun reintentarAhora() = Envios.programar(getApplication())
    /** Columnas que se muestran en la tabla (las que la hoja sí tiene). */
    var columnas by mutableStateOf(CAMPOS)

    /** Clave efectiva: SIEMPRE la incluida en el APK; la escrita en Configuración solo si el APK no trae una. */
    fun claveGroq() = BuildConfig.GROQ_KEY.ifBlank { groqKey.trim() }
    val claveIncluida = BuildConfig.GROQ_KEY.isNotBlank()

    fun configCompleta() = servidor.isNotBlank() && usuario.isNotBlank() && clave.isNotBlank() && claveGroq().isNotBlank()

    fun archivoFoto(): File = File(getApplication<Application>().cacheDir, "fotos/hoja.jpg").also { it.parentFile?.mkdirs() }

    fun guardarConfig() {
        prefs.edit().putString("servidor", servidor.trim()).putString("usuario", usuario.trim())
            .putString("clave", clave).putString("groq", groqKey.trim()).putString("modelo", modelo.trim()).apply()
        siiada = null
        pantalla = Pantalla.INICIO
    }

    fun probarConexion() {
        mensaje = "Probando conexión con SIIADA..."
        viewModelScope.launch {
            mensaje = try {
                val n = withContext(Dispatchers.IO) { cliente().salasActivas().size }
                "Conexión correcta: $n salas activas hoy en SIIADA"
            } catch (e: Exception) {
                siiada = null
                "No se pudo conectar: ${e.message}"
            }
        }
    }

    private fun cliente(): Siiada {
        siiada?.let { return it }
        val c = Siiada(servidor.trim())
        c.login(usuario.trim(), clave)
        siiada = c
        return c
    }

    fun nombreDia(d: LocalDate) =
        d.dayOfWeek.getDisplayName(TextStyle.FULL, Locale("es", "CO")).replaceFirstChar { it.uppercase() } +
            " %02d/%02d".format(d.dayOfMonth, d.monthValue)

    // ---------- Flujo con ChatGPT ----------
    /** true cuando los datos vienen pegados desde ChatGPT (sin foto en la app). */
    var modoChatGPT by mutableStateOf(false)
    var errorPegado by mutableStateOf("")

    /** El operario pegó la respuesta de ChatGPT: se lee y se pasa a elegir los días. */
    /** Huella de la última respuesta procesada (para no volver a leer la misma del portapapeles). */
    private var ultimaHuella: Int = prefs.getInt("ultimaHuella", 0)

    /** ¿Este texto parece una respuesta de ChatGPT para RAAT que todavía no se procesó? */
    fun esRespuestaNueva(texto: String) =
        texto.contains("\"fechas\"") && texto.contains("{") && texto.hashCode() != ultimaHuella

    // ---------- Tanda: varias hojas en una sola respuesta ----------
    val tanda = mutableStateListOf<LecturaHoja>()
    var indiceTanda by mutableStateOf(0)
    private var textoTanda = ""

    fun haySiguiente() = indiceTanda < tanda.size - 1

    fun pegarRespuesta(texto: String) {
        try {
            val hojas = ChatGpt.leerVarias(texto)
            ultimaHuella = texto.hashCode()
            prefs.edit().putInt("ultimaHuella", ultimaHuella).apply()
            tanda.clear(); tanda.addAll(hojas)
            textoTanda = texto
            iniciarHoja(0)
        } catch (e: Exception) {
            errorPegado = e.message ?: e.toString()
        }
    }

    /** Pasa a la siguiente hoja de la tanda (después de enviar o al saltar una). */
    fun siguienteHoja() {
        if (!haySiguiente()) { nuevaHoja(); return }
        iniciarHoja(indiceTanda + 1)
    }

    private fun iniciarHoja(i: Int) {
        try {
            indiceTanda = i
            val l = tanda[i]
            sala = null; avisoSala = ""; secciones.clear(); dias.clear(); bitacora.clear()
            hoy = LocalDate.now(ZoneId.of("America/Bogota"))
            lectura = l
            modoChatGPT = true
            foto = null; fotoHoja = null
            errorPegado = ""
            diasElegidos.clear()
            val fechas = fechasPegadas()
            // Días automáticos: todas las fechas de la última semana que trae la hoja.
            // La vista previa solo muestra lo que falta o cambia frente a SIIADA.
            val recientes = fechas.filter { !it.isBefore(hoy.minusDays(6)) }
            diasElegidos.addAll(recientes.ifEmpty { fechas.takeLast(2) })
            pantalla = Pantalla.ANALIZANDO
            mensaje = if (tanda.size > 1) "Hoja ${i + 1} de ${tanda.size}: comparando con SIIADA..." else "Comparando con SIIADA..."
            viewModelScope.launch {
                try { continuarConSala(l) } catch (e: Exception) { mensaje = e.message ?: e.toString(); pantalla = Pantalla.ERROR }
            }
        } catch (e: Exception) {
            errorPegado = e.message ?: e.toString()
        }
    }

    // ---------- Borrador: retomar el trabajo si Android cierra la app ----------
    /** Se llama cuando RAAT pasa a segundo plano: guarda lo que se está haciendo. */
    fun guardarBorrador() {
        val b = org.json.JSONObject()
        when {
            modoChatGPT && pantalla in setOf(Pantalla.REVISION, Pantalla.DIAS, Pantalla.ANALIZANDO) && textoTanda.isNotBlank() -> {
                b.put("texto", textoTanda).put("indice", indiceTanda)
                    .put("dias", org.json.JSONArray(diasElegidos.map { it.toString() }))
                    .put("sala", sala?.nombreSala ?: "")
                val sj = org.json.JSONArray()
                secciones.forEach { s ->
                    val v = org.json.JSONObject(); CAMPOS.forEach { c -> v.put(c, s.valores[c] ?: "") }
                    sj.put(org.json.JSONObject().put("fecha", s.fecha.toString()).put("opc", s.opc).put("enviar", s.enviar).put("valores", v))
                }
                val dj = org.json.JSONArray()
                dias.forEach { d ->
                    val rj = org.json.JSONArray()
                    d.riegos.forEach { r -> rj.put(org.json.JSONObject().put("valor", r.valor).put("turno", r.turno ?: -1)) }
                    dj.put(org.json.JSONObject().put("fecha", d.fecha.toString()).put("comentario", d.comentario)
                        .put("enviarComentario", d.enviarComentario).put("reiniciar", d.reiniciar).put("riegos", rj))
                }
                b.put("secciones", sj).put("obs", dj)
            }
            pantalla == Pantalla.LISTO && haySiguiente() -> b.put("texto", textoTanda).put("indice", indiceTanda + 1).put("nueva", true)
            else -> { prefs.edit().remove("borrador").apply(); return }
        }
        prefs.edit().putString("borrador", b.toString()).apply()
    }

    private fun borrarBorrador() = prefs.edit().remove("borrador").apply()

    /** Al abrir RAAT: si quedó un trabajo a medias, se retoma donde iba. */
    private fun restaurarBorrador() {
        val s = prefs.getString("borrador", null) ?: return
        borrarBorrador()
        try {
            val b = org.json.JSONObject(s)
            val hojas = ChatGpt.leerVarias(b.getString("texto"))
            tanda.clear(); tanda.addAll(hojas); textoTanda = b.getString("texto")
            val i = b.optInt("indice").coerceIn(0, hojas.size - 1)
            if (b.optBoolean("nueva")) { iniciarHoja(i); return }
            indiceTanda = i
            lectura = hojas[i]; modoChatGPT = true
            hoy = LocalDate.now(ZoneId.of("America/Bogota"))
            diasElegidos.clear()
            val dj = b.optJSONArray("dias") ?: org.json.JSONArray()
            for (k in 0 until dj.length()) diasElegidos.add(LocalDate.parse(dj.getString(k)))
            pantalla = Pantalla.ANALIZANDO
            mensaje = "Retomando donde ibas..."
            viewModelScope.launch {
                try {
                    val lista = withContext(Dispatchers.IO) { cliente().salasActivas() }
                    salas = lista
                    elegirSalaAutomatica(hojas[i], lista)
                    lista.firstOrNull { it.nombreSala == b.optString("sala") }?.let { sala = it; avisoSala = "" }
                    val sa = sala
                    if (sa == null) { pantalla = Pantalla.REVISION; return@launch }
                    cargarDias(sa)
                    // Se vuelven a poner los números corregidos y lo que se había elegido.
                    val sj = b.optJSONArray("secciones") ?: org.json.JSONArray()
                    for (k in 0 until sj.length()) {
                        val o = sj.getJSONObject(k)
                        val sec = secciones.firstOrNull { it.fecha.toString() == o.getString("fecha") && it.opc == o.getInt("opc") } ?: continue
                        sec.enviar = o.getBoolean("enviar")
                        val v = o.getJSONObject("valores"); CAMPOS.forEach { c -> sec.valores[c] = v.optString(c) }
                    }
                    val oj = b.optJSONArray("obs") ?: org.json.JSONArray()
                    for (k in 0 until oj.length()) {
                        val o = oj.getJSONObject(k)
                        val d = dias.firstOrNull { it.fecha.toString() == o.getString("fecha") } ?: continue
                        d.comentario = o.optString("comentario"); d.enviarComentario = o.optBoolean("enviarComentario"); d.reiniciar = o.optBoolean("reiniciar")
                        o.optJSONArray("riegos")?.let { rj ->
                            d.riegos.clear()
                            for (q in 0 until rj.length()) {
                                val r = rj.getJSONObject(q); val t = r.optInt("turno", -1)
                                d.riegos.add(RiegoHoja(r.optString("valor"), if (t < 0) null else t))
                            }
                        }
                    }
                } catch (e: Exception) { mensaje = e.message ?: e.toString(); pantalla = Pantalla.ERROR }
            }
        } catch (_: Exception) { }
    }

    private fun fechasPegadas(): List<LocalDate> =
        (lectura?.fechas ?: emptyList()).mapNotNull { ChatGpt.aFecha(it.fecha, hoy) }.distinct().sorted()

    // ---------- Días a registrar ----------
    val diasElegidos = mutableStateListOf<LocalDate>()

    /** Con foto: los últimos 7 días. Con ChatGPT: las fechas que trae la respuesta. */
    fun opcionesDias(): List<LocalDate> =
        if (modoChatGPT) fechasPegadas().takeLast(14) else (6 downTo 0).map { hoy.minusDays(it.toLong()) }

    fun alternarDia(d: LocalDate) {
        if (d in diasElegidos) diasElegidos.remove(d) else diasElegidos.add(d)
    }

    private fun avisar(t: String) { viewModelScope.launch(Dispatchers.Main) { mensaje = t } }

    private fun nuevoGroq() = Groq(claveGroq(), modelo.trim()).apply {
        alEsperar = { s -> avisar("Límite de uso de la IA: esperando $s segundos...") }
    }

    /** Se llama cuando la cámara devolvió la foto: se prepara y se pregunta qué días registrar. */
    fun fotoTomada() {
        pantalla = Pantalla.ANALIZANDO
        mensaje = "Preparando la foto..."
        hoy = LocalDate.now(ZoneId.of("America/Bogota"))
        viewModelScope.launch {
            try {
                fotoHoja = withContext(Dispatchers.IO) { cargarFoto(archivoFoto()) }
                if (diasElegidos.isEmpty()) { diasElegidos.add(hoy.minusDays(1)); diasElegidos.add(hoy) }
                pantalla = Pantalla.DIAS
            } catch (e: Exception) {
                mensaje = e.message ?: e.toString()
                pantalla = Pantalla.ERROR
            }
        }
    }

    /** Gira la hoja 90° a la derecha. */
    fun girarHoja() {
        val b = fotoHoja ?: return
        fotoHoja = rotar(b, 90)
    }

    /**
     * Lectura automática de los días elegidos:
     *  1) la IA mira la hoja completa: encabezado, si está girada y dónde quedan más o menos esas fechas;
     *  2) esa zona se corta en franjas finas (así la IA lee bien cada número) y se leen;
     *  3) de lo leído se toman solo los días elegidos (si una fecha sale en dos franjas, gana la más completa).
     */
    fun leerDias() {
        if (modoChatGPT) {
            val l = lectura ?: return
            if (diasElegidos.isEmpty()) return
            pantalla = Pantalla.ANALIZANDO
            viewModelScope.launch {
                try { continuarConSala(l) } catch (e: Exception) { mensaje = e.message ?: e.toString(); pantalla = Pantalla.ERROR }
            }
            return
        }
        val hoja0 = fotoHoja ?: return
        val dias = diasElegidos.sorted()
        if (dias.isEmpty()) return
        pantalla = Pantalla.ANALIZANDO
        mensaje = "Buscando la sala y los días en la hoja..."
        viewModelScope.launch {
            try {
                val ejemplos = memoria.ejemplosParaIA()
                if (BuildConfig.GEMINI_KEY.isNotBlank()) {
                    // Gemini lee la hoja completa en una sola consulta.
                    mensaje = "Leyendo la hoja con IA (Gemini)..."
                    val gemini = Gemini(BuildConfig.GEMINI_KEY, BuildConfig.GEMINI_MODELO).apply {
                        alEsperar = { s -> avisar(if (s == 0) "La IA está ocupada: probando con otro modelo..." else "La IA está ocupada: reintentando en $s segundos...") }
                    }
                    val l = withContext(Dispatchers.IO) { gemini.leerHoja(jpeg(hoja0, 3000), dias, ejemplos) }
                    foto = hoja0
                    lectura = l
                    continuarConSala(l)
                    return@launch
                }
                val groq = nuevoGroq()
                val (l, zona) = withContext(Dispatchers.IO) {
                    var hoja = hoja0
                    var u = groq.ubicar(jpeg(hoja, 2000), dias)
                    if (u.giro != 0) {
                        hoja = rotar(hoja, u.giro)
                        val derecha = hoja
                        viewModelScope.launch(Dispatchers.Main) { fotoHoja = derecha }
                        avisar("Hoja enderezada. Buscando los días...")
                        u = groq.ubicar(jpeg(hoja, 2000), dias).let { it.copy(cultivo = it.cultivo.ifBlank { u.cultivo }, celda = it.celda.ifBlank { u.celda }) }
                    }
                    // Zona aproximada de las fechas elegidas, con margen (la ubicación de la IA no es exacta).
                    val (z1, z2) = if (u.bloques.isEmpty()) 100 to 1000 else
                        (u.bloques.minOf { it.first } - 120).coerceAtLeast(0) to (u.bloques.maxOf { it.second } + 120).coerceAtMost(1000)
                    val leidas = mutableListOf<LecturaFecha>()
                    fun leerZona(a: Int, b: Int, etiqueta: String) {
                        val franjas = franjas(a, b)
                        franjas.forEachIndexed { i, (y1, y2) ->
                            avisar("$etiqueta: parte ${i + 1} de ${franjas.size}...")
                            val f = cortarFranja(hoja, y1, y2)
                            leidas += groq.leerFranja(jpeg(f, 2000), u.tipoHoja, ejemplos)
                        }
                    }
                    leerZona(z1, z2, "Leyendo los días elegidos")
                    // Si falta algún día, se revisa el resto de la tabla.
                    if (dias.any { d -> leidas.none { coincideFecha(it.fecha, d) } } && (z1 > 100 || z2 < 1000)) {
                        if (z1 > 100) leerZona(100, z1 + 60, "Buscando los días que faltan")
                        if (z2 < 1000 && dias.any { d -> leidas.none { coincideFecha(it.fecha, d) } }) leerZona(z2 - 60, 1000, "Buscando los días que faltan")
                    }
                    val elegidas = dias.mapNotNull { d -> leidas.filter { coincideFecha(it.fecha, d) }.maxByOrNull { puntaje(it) } }
                    LecturaHoja(u.celda, u.cultivo, u.tipoHoja, elegidas, "") to cortarFranja(hoja, z1, z2)
                }
                foto = zona
                lectura = l
                continuarConSala(l)
            } catch (e: Exception) {
                mensaje = e.message ?: e.toString()
                pantalla = Pantalla.ERROR
            }
        }
    }

    /** Modo manual (respaldo): el operario marca los renglones. [x1..y2] van de 0 a 1. */
    fun leer(x1: Float, y1: Float, x2: Float, y2: Float) {
        val hoja = fotoHoja ?: return
        val dias = diasElegidos.sorted().ifEmpty { listOf(hoy.minusDays(1), hoy) }
        pantalla = Pantalla.ANALIZANDO
        mensaje = "Leyendo la hoja con IA..."
        viewModelScope.launch {
            try {
                val (recorte, jpegHoja, jpegRecorte) = withContext(Dispatchers.IO) {
                    val rx = (minOf(x1, x2) * hoja.width).toInt().coerceIn(0, hoja.width - 1)
                    val ry = (minOf(y1, y2) * hoja.height).toInt().coerceIn(0, hoja.height - 1)
                    val rw = (kotlin.math.abs(x2 - x1) * hoja.width).toInt().coerceIn(1, hoja.width - rx)
                    val rh = (kotlin.math.abs(y2 - y1) * hoja.height).toInt().coerceIn(1, hoja.height - ry)
                    val r = Bitmap.createBitmap(hoja, rx, ry, rw, rh)
                    Triple(r, jpeg(hoja, 2000), jpeg(r, 2000))
                }
                foto = recorte
                val ejemplos = memoria.ejemplosParaIA()
                val l = withContext(Dispatchers.IO) {
                    if (BuildConfig.GEMINI_KEY.isNotBlank()) {
                        Gemini(BuildConfig.GEMINI_KEY, BuildConfig.GEMINI_MODELO).apply {
                            alEsperar = { s -> avisar(if (s == 0) "La IA está ocupada: probando con otro modelo..." else "La IA está ocupada: reintentando en $s segundos...") }
                        }.leerRecorte(jpegRecorte, jpegHoja, dias, ejemplos)
                    } else {
                        nuevoGroq().leerHoja(jpegHoja, jpegRecorte, dias, ejemplos)
                    }
                }
                lectura = l
                continuarConSala(l)
            } catch (e: Exception) {
                mensaje = e.message ?: e.toString()
                pantalla = Pantalla.ERROR
            }
        }
    }

    private suspend fun continuarConSala(l: LecturaHoja) {
        mensaje = "Buscando la sala en SIIADA..."
        val lista = withContext(Dispatchers.IO) { cliente().salasActivas() }
        salas = lista
        elegirSalaAutomatica(l, lista)
        val s = sala
        if (s == null) {
            pantalla = Pantalla.REVISION   // el operario elige la sala a mano
            return
        }
        cargarDias(s)
    }

    /** El operario corrige a mano el número de cultivo que la IA leyó mal. Se recuerda para la próxima. */
    fun corregirCultivo(nuevo: String) {
        val l = lectura ?: return
        val n = nuevo.trim()
        if (n.isBlank() || n == l.cultivo) return
        memoria.recordarCultivoLeido(l.celda, l.cultivo, n)
        val corregida = l.copy(cultivo = n)
        lectura = corregida
        val antes = sala
        elegirSalaAutomatica(corregida, salas)
        val s = sala
        if (s != null && s != antes) {
            pantalla = Pantalla.ANALIZANDO
            mensaje = "Cargando ${s.nombreSala} desde SIIADA..."
            viewModelScope.launch {
                try { cargarDias(s) } catch (e: Exception) { mensaje = e.message ?: e.toString(); pantalla = Pantalla.ERROR }
            }
        }
    }

    // ---------- Estado de las salas (checklist) ----------
    val estadoSalas = mutableStateListOf<EstadoSala>()
    var cargandoSalas by mutableStateOf(false)
    var errorSalas by mutableStateOf("")
    var diasEstado by mutableStateOf(3)

    /** Revisa en SIIADA (solo lectura) qué turnos tiene registrados cada sala activa. */
    fun abrirEstadoSalas() {
        pantalla = Pantalla.SALAS
        hoy = LocalDate.now(ZoneId.of("America/Bogota"))
        cargandoSalas = true; errorSalas = ""
        viewModelScope.launch {
            try {
                val fechas = (diasEstado - 1 downTo 0).map { hoy.minusDays(it.toLong()) }
                val lista = withContext(Dispatchers.IO) { cliente().salasActivas() }
                salas = lista
                val limite = kotlinx.coroutines.sync.Semaphore(4)
                val resultado = withContext(Dispatchers.IO) {
                    kotlinx.coroutines.coroutineScope {
                        lista.map { s ->
                            async {
                                limite.acquire()
                                try {
                                    val c = cliente()
                                    val det = fechas.associateWith { f -> c.leerDia(s, f) }
                                    EstadoSala(s, det.mapValues { (_, d) -> !d.turnoVacio(1) to !d.turnoVacio(3) }, detalle = det)
                                } catch (e: Exception) {
                                    EstadoSala(s, emptyMap(), e.message ?: "Error")
                                } finally { limite.release() }
                            }
                        }.map { it.await() }
                    }
                }
                estadoSalas.clear()
                // Primero las que tienen faltantes, después por nombre de sala.
                estadoSalas.addAll(resultado.sortedWith(compareBy({ it.alDia(hoy) }, { claveSala(it.sala.nombreSala).length }, { claveSala(it.sala.nombreSala) })))
            } catch (e: Exception) {
                errorSalas = e.message ?: e.toString()
            }
            cargandoSalas = false
        }
    }

    /** Botón "Atrás" (y el botón atrás de Android). */
    fun puedeVolver() = pantalla in setOf(Pantalla.SALAS, Pantalla.HISTORICO, Pantalla.CONFIG, Pantalla.DIAS, Pantalla.MARCAR, Pantalla.REVISION, Pantalla.ERROR, Pantalla.LISTO)

    fun volver() {
        when (pantalla) {
            Pantalla.CONFIG, Pantalla.HISTORICO, Pantalla.SALAS -> pantalla = Pantalla.INICIO
            Pantalla.MARCAR, Pantalla.REVISION -> pantalla = if (fotoHoja != null || modoChatGPT) Pantalla.DIAS else Pantalla.INICIO
            Pantalla.DIAS, Pantalla.ERROR, Pantalla.LISTO -> nuevaHoja()
            else -> {}
        }
    }

    private fun elegirSalaAutomatica(l0: LecturaHoja, lista: List<SalaActiva>) {
        // Si antes se corrigió a mano el cultivo que la IA lee en esta celda, se usa lo aprendido.
        val l = memoria.cultivoCorregido(l0.celda, l0.cultivo)?.let { l0.copy(cultivo = it) } ?: l0
        if (l !== l0) lectura = l
        // Si antes se corrigió esta celda a mano (ej. "5U" -> "Sala 5V"), se usa lo aprendido.
        val celdaAprendida = memoria.salaPorCelda(l.celda)
        val porCelda = if (l.celda.isBlank()) null else
            lista.firstOrNull { claveSala(it.nombreSala) == claveSala(l.celda) }
                ?: celdaAprendida?.let { n -> lista.firstOrNull { it.nombreSala == n } }
        val porCultivo = if (l.cultivo.isBlank()) null else lista.firstOrNull { it.cultivo == l.cultivo }
        sala = porCelda ?: porCultivo
        avisoSala = when {
            porCelda == null && porCultivo == null ->
                "No encontré la celda \"${l.celda}\" ni el cultivo \"${l.cultivo}\" entre las salas activas. Elige la sala."
            porCelda == null ->
                "No encontré la celda \"${l.celda}\". Usé el cultivo ${l.cultivo}, que está en ${porCultivo!!.nombreSala}. Confirma."
            porCultivo != null && porCultivo != porCelda && !memoria.cultivoConfirmado(porCelda.nombreSala, porCelda.cultivo) ->
                "OJO: la celda dice ${porCelda.nombreSala}, pero el cultivo ${l.cultivo} está en ${porCultivo.nombreSala}. Revisa la sala."
            l.cultivo.isNotBlank() && porCelda.cultivo != l.cultivo && !memoria.cultivoConfirmado(porCelda.nombreSala, porCelda.cultivo) ->
                "OJO: la hoja dice cultivo ${l.cultivo}, pero en ${porCelda.nombreSala} SIIADA tiene el cultivo ${porCelda.cultivo}."
            else -> ""
        }
    }

    /** El operario confirma que la sala elegida es la correcta: se recuerda para la próxima. */
    fun confirmarSala() {
        val s = sala ?: return
        memoria.confirmarCultivo(s.nombreSala, s.cultivo)
        lectura?.let { memoria.recordarCelda(it.celda, s.nombreSala) }
        avisoSala = ""
    }

    fun cambiarSala(s: SalaActiva) {
        sala = s
        avisoSala = ""
        memoria.confirmarCultivo(s.nombreSala, s.cultivo)
        lectura?.let { memoria.recordarCelda(it.celda, s.nombreSala) }
        pantalla = Pantalla.ANALIZANDO
        mensaje = "Cargando ${s.nombreSala} desde SIIADA..."
        viewModelScope.launch {
            try { cargarDias(s) } catch (e: Exception) {
                mensaje = e.message ?: e.toString(); pantalla = Pantalla.ERROR
            }
        }
    }

    private suspend fun cargarDias(s: SalaActiva) {
        val l = lectura ?: return
        val fechas = diasElegidos.sorted().ifEmpty { listOf(hoy.minusDays(1), hoy) }
        val enSiiadaPorDia = withContext(Dispatchers.IO) {
            val c = cliente()
            fechas.associateWith { c.leerDia(s, it) }
        }
        secciones.clear()
        dias.clear()
        val incubacion = l.tipoHoja.contains("incub", ignoreCase = true)

        fun agregar(fecha: LocalDate, opc: Int, lf: LecturaFecha?, d: DiaSiiada) {
            val t = (if (opc == 1) lf?.manana else lf?.tarde) ?: LecturaTurno()
            val enSiiada = (d.turnos[opc] ?: emptyMap()) + ("riego" to (if (opc == 1) d.r2Am else d.r2Pm))
            val vacio = d.turnoVacio(opc)
            // Solo se muestran los turnos que la hoja trae escritos.
            if (!t.tieneDatos()) return
            // El riego no va en la tabla: se maneja aparte, por día, eligiendo mañana o tarde.
            val leidos = CAMPOS.associateWith { c -> if (c == "riego" || (incubacion && c !in setOf("cs", "cm", "ci"))) "" else (t.valores[c] ?: "") }
            if (leidos.values.all { it.isBlank() }) return
            val tempsIguales = !vacio && listOf("cs", "cm", "ci").all { c -> mismoNumero(leidos[c], enSiiada[c]) }
            // Si SIIADA ya tiene exactamente las mismas temperaturas, no hace falta mostrarlas.
            if (tempsIguales) return
            val pasado = fecha.isBefore(hoy)
            secciones.add(
                Seccion(
                    fecha = fecha, opc = opc,
                    titulo = nombreDia(fecha) + " · " + (if (opc == 1) "Mañana" else "Tarde"),
                    yaEnSiiada = !vacio, pendiente = vacio && pasado,
                    dudosos = t.dudosos,
                    valoresIniciales = leidos,
                    enSiiada = enSiiada,
                    enviarInicial = vacio,
                    etiqueta = when { vacio && pasado -> "FALTA"; vacio -> "NUEVO"; else -> "CAMBIA" },
                )
            )
        }
        for (f in fechas) {
            val lf = l.buscar(f)
            val d = enSiiadaPorDia.getValue(f)
            val dia = DiaRevision(f, d, lf?.observaciones ?: "")
            // Riegos de la hoja (mañana y tarde). Si ChatGPT puso el mismo número en las dos, va una sola vez y hay que elegir.
            if (!incubacion && lf != null) {
                val am = normalizar("riego", lf.manana.valores["riego"].orEmpty())
                val pm = normalizar("riego", lf.tarde.valores["riego"].orEmpty())
                when {
                    am.isNotBlank() && pm.isNotBlank() && mismoNumero(am, pm) -> { dia.riegos.add(RiegoHoja(am, null)); dia.riegoRepetido = true }
                    else -> {
                        if (am.isNotBlank()) dia.riegos.add(RiegoHoja(am, 1))
                        if (pm.isNotBlank()) dia.riegos.add(RiegoHoja(pm, 3))
                    }
                }
            }
            dias.add(dia)
            agregar(f, 1, lf, d)
            agregar(f, 3, lf, d)
        }

        // Columnas visibles: C.S, C.M y C.I siempre; Aire, HR y Riego solo si la hoja los trae.
        columnas = CAMPOS.filter { c -> c in setOf("cs", "cm", "ci") || secciones.any { (it.valores[c] ?: "").isNotBlank() } }

        // Valor anterior de cada turno para detectar saltos raros (ej. 18 -> 78).
        var previo: Map<String, String> = emptyMap()
        for (sec in secciones) {
            sec.anterior = previo
            previo = CAMPOS.associateWith { c -> (sec.valores[c] ?: "").ifBlank { sec.enSiiada[c] ?: "" } }
        }
        pantalla = Pantalla.REVISION
    }

    fun puedeEnviar() = sala != null && !hayErrores() && (
        secciones.any { it.enviar } || hayRiegos() ||
            dias.any { it.cambiaComentario() || it.reiniciar != it.siiada.reiniciar }
        )

    fun hayErrores() = secciones.any { s -> s.enviar && CAMPOS.any { s.revision(it).nivel == Nivel.ERROR } } || errorRiegos().isNotBlank()

    /** Riegos sin franja elegida o dos riegos en la misma franja. */
    fun errorRiegos(): String {
        for (d in dias) {
            val activos = d.riegos.filter { it.turno != 0 && it.valor.isNotBlank() }
            if (activos.any { it.turno == null }) return "Elige si el riego de ${nombreDia(d.fecha)} es de mañana o de tarde."
            if (activos.count { it.turno == 1 } > 1 || activos.count { it.turno == 3 } > 1) return "En ${nombreDia(d.fecha)} hay dos riegos en la misma franja: deja uno en mañana y otro en tarde."
        }
        return ""
    }
    fun alertas(): List<String> = secciones.filter { it.enviar }.flatMap { s ->
        CAMPOS.mapNotNull { c ->
            val r = s.revision(c)
            if (r.nivel == Nivel.ALERTA) "${s.titulo}: ${ETIQUETAS[c]} = ${s.valores[c]} (${r.motivo})" else null
        }
    }

    /** Resumen de lo que se va a enviar, para la confirmación. */
    fun resumen(): List<String> {
        val r = mutableListOf<String>()
        val s = sala ?: return r
        r.add("Sala: ${s.nombreSala} · Cultivo ${s.cultivo}")
        for (sec in secciones.filter { it.enviar }) {
            val v = CAMPOS.filter { (sec.valores[it] ?: "").isNotBlank() }
                .joinToString("  ") { "${ETIQUETAS[it]} ${sec.valores[it]}" }
            r.add(sec.titulo + (if (sec.yaEnSiiada) " (REEMPLAZA lo que hay en SIIADA)" else "") + ":  " + v)
        }
        for (d in dias) {
            val am = riegoAEnviar(d.fecha, 1); val pm = riegoAEnviar(d.fecha, 3)
            if (am.isNotBlank() || pm.isNotBlank()) r.add("Riego (R2) ${nombreDia(d.fecha)}: mañana ${am.ifBlank { "sin cambio" }} · tarde ${pm.ifBlank { "sin cambio" }}")
            if (d.cambiaComentario()) r.add("Observación nueva ${nombreDia(d.fecha)}: ${d.comentario.trim()}")
            if (d.reiniciar && !d.siiada.reiniciar) r.add("Reiniciar conteo de riego desde ${nombreDia(d.fecha)}")
        }
        return r
    }

    /** Riego (R2) que hay que mandar para un día y franja: el que el operario puso en esa franja, si es distinto de SIIADA. */
    fun riegoAEnviar(fecha: LocalDate, opc: Int): String {
        val d = dias.firstOrNull { it.fecha == fecha } ?: return ""
        val r = d.riegos.firstOrNull { it.turno == opc }?.valor?.trim().orEmpty()
        val actual = if (opc == 1) d.siiada.r2Am else d.siiada.r2Pm
        return if (r.isNotBlank() && !mismoNumero(r, actual)) r else ""
    }

    private fun hayRiegos() = dias.any { riegoAEnviar(it.fecha, 1).isNotBlank() || riegoAEnviar(it.fecha, 3).isNotBlank() }

    /** Arma el paquete con todo lo revisado (no depende de la pantalla: se puede enviar después). */
    private fun armarPaquete(s: SalaActiva): org.json.JSONObject {
        val dj = org.json.JSONArray()
        for (d in dias) {
            val turnos = org.json.JSONArray()
            secciones.filter { it.fecha == d.fecha && it.enviar }.forEach { sec ->
                val v = org.json.JSONObject()
                CAMPOS.forEach { c -> v.put(c, if (c == "riego") "" else (sec.valores[c] ?: "").trim()) }
                turnos.put(org.json.JSONObject().put("opc", sec.opc).put("titulo", sec.titulo).put("valores", v))
            }
            dj.put(org.json.JSONObject()
                .put("fecha", d.fecha.toString())
                .put("nombre", nombreDia(d.fecha))
                .put("turnos", turnos)
                .put("reiniciar", d.reiniciar)
                .put("cambiaReinicio", d.reiniciar != d.siiada.reiniciar)
                .put("riegoAm", riegoAEnviar(d.fecha, 1))
                .put("riegoPm", riegoAEnviar(d.fecha, 3))
                .put("comentario", if (d.cambiaComentario()) d.comentarioFinal() else org.json.JSONObject.NULL))
        }
        return org.json.JSONObject()
            .put("id", java.util.UUID.randomUUID().toString())
            .put("sala", org.json.JSONObject().put("idn", s.idn).put("cultivo", s.cultivo).put("ubicacion", s.ubicacion)
                .put("nombreSala", s.nombreSala).put("bolsas", s.bolsas))
            .put("lineas", org.json.JSONArray(resumen().drop(1)))
            .put("dias", dj)
            .put("intentos", 0)
    }

    /**
     * Enviar: primero se GUARDA en la tablet (no se pierde nada) y luego se intenta mandar.
     * Si no hay conexión, queda pendiente y se manda solo cuando vuelva internet.
     */
    fun enviar() {
        val s = sala ?: return
        // La app aprende de los números corregidos a mano.
        for (sec in secciones.filter { it.enviar }) {
            for (campo in CAMPOS) memoria.recordarCorreccion(s.nombreSala, campo, sec.leidos[campo] ?: "", (sec.valores[campo] ?: "").trim())
        }
        val paquete = armarPaquete(s)
        memoria.encolar(paquete)
        val id = paquete.getString("id")
        pantalla = Pantalla.ENVIANDO
        bitacora.clear()
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { Envios.enviarPaquete(cliente(), paquete) { anotar(it) } }
                memoria.actualizarEnvio(id, Envios.ENVIADO, "")
                envioPendiente = false
            } catch (e: Exception) {
                siiada = null
                memoria.actualizarEnvio(id, Envios.PENDIENTE, e.message ?: e.toString(), 1)
                Envios.programar(getApplication())
                envioPendiente = true
                mensaje = e.message ?: e.toString()
            }
            pantalla = Pantalla.LISTO
        }
    }

    private fun anotar(t: String) { viewModelScope.launch(Dispatchers.Main) { bitacora.add(t) } }

    fun nuevaHoja() {
        tanda.clear(); indiceTanda = 0; textoTanda = ""; borrarBorrador()
        lectura = null; foto = null; fotoHoja = null; diasElegidos.clear(); modoChatGPT = false; errorPegado = ""; sala = null; avisoSala = ""
        secciones.clear(); dias.clear(); bitacora.clear()
        hoy = LocalDate.now(ZoneId.of("America/Bogota"))
        pantalla = Pantalla.INICIO
    }

    companion object {
        fun rotar(b: Bitmap, grados: Int): Bitmap =
            Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(grados.toFloat()) }, true)

        /** Franjas de 150/1000 de alto, avanzando de a 100 (se solapan), que cubren a..b. */
        fun franjas(a: Int, b: Int): List<Pair<Int, Int>> {
            val r = mutableListOf<Pair<Int, Int>>()
            var y = a.coerceIn(0, 850)
            while (true) {
                val y2 = minOf(y + 150, 1000)
                r.add(y to y2)
                if (y2 >= b || y2 >= 1000) break
                y += 100
            }
            return r
        }

        fun cortarFranja(b: Bitmap, y1: Int, y2: Int): Bitmap {
            val a = (b.height * y1 / 1000).coerceIn(0, b.height - 1)
            val h = (b.height * (y2 - y1) / 1000).coerceIn(1, b.height - a)
            return Bitmap.createBitmap(b, 0, a, b.width, h)
        }

        /** Qué tan completa es una lectura (para elegir entre franjas repetidas). */
        fun puntaje(f: LecturaFecha) = (f.manana.valores.values + f.tarde.valores.values).count { it.isNotBlank() }

        /** Carga la foto girada según EXIF, con el lado mayor de máx. 3000 px. */
        fun cargarFoto(f: File): Bitmap {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f.path, opts)
            var muestra = 1
            while (maxOf(opts.outWidth, opts.outHeight) / (muestra * 2) >= 3000) muestra *= 2
            val bmp0 = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = muestra })
                ?: throw Exception("No se pudo leer la foto")
            val giro = when (ExifInterface(f.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
            val escala = minOf(1f, 3000f / maxOf(bmp0.width, bmp0.height))
            val m = Matrix().apply { postRotate(giro); postScale(escala, escala) }
            return Bitmap.createBitmap(bmp0, 0, 0, bmp0.width, bmp0.height, m, true)
        }

        /** JPEG con el lado mayor de máx. [maximo] px (límite de tamaño de Groq). */
        fun jpeg(b: Bitmap, maximo: Int): ByteArray {
            val e = minOf(1f, maximo.toFloat() / maxOf(b.width, b.height))
            val r = if (e < 1f) Bitmap.createScaledBitmap(b, (b.width * e).toInt(), (b.height * e).toInt(), true) else b
            val out = ByteArrayOutputStream()
            r.compress(Bitmap.CompressFormat.JPEG, 88, out)
            return out.toByteArray()
        }
    }
}
