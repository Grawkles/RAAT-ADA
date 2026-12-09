package com.agricola.hojas

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ---------- Paleta RAAT ----------
object C {
    val Verde = Color(0xFF1E7A46)
    val VerdeOscuro = Color(0xFF0F4D2C)
    val VerdeSuave = Color(0xFFE6F4EA)
    val Lima = Color(0xFF7CB342)
    val Fondo = Color(0xFFF3F5F0)
    val Tarjeta = Color.White
    val Texto = Color(0xFF17241B)
    val Gris = Color(0xFF66705F)
    val Linea = Color(0xFFE3E8DF)
    val Ambar = Color(0xFFF59E0B)
    val AmbarSuave = Color(0xFFFFF4D6)
    val Rojo = Color(0xFFD93025)
    val RojoSuave = Color(0xFFFDE7E5)
    val Naranja = Color(0xFFE8710A)
    val NaranjaSuave = Color(0xFFFFEBD9)
}

class MainActivity : ComponentActivity() {
    private val logica: Logica by viewModels()
    private val actualizador: Actualizador by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) recibirCompartido(intent)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    actualizador.consultar()
                    delay(60 * 60_000L)
                }
            }
        }
        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = C.Verde, onPrimary = Color.White,
                    background = C.Fondo, surface = C.Tarjeta, onSurface = C.Texto,
                    secondaryContainer = C.VerdeSuave,
                ),
            ) {
                Surface(Modifier.fillMaxSize(), color = C.Fondo) { App(logica, actualizador, lifecycle) }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        // Si Android cierra RAAT mientras está en segundo plano, al volver se retoma donde iba.
        logica.guardarBorrador()
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        recibirCompartido(intent)
    }

    /** En ChatGPT: Compartir la respuesta -> RAAT. Se lee directo, sin copiar ni pegar. */
    private fun recibirCompartido(intent: android.content.Intent?) {
        if (intent?.action == android.content.Intent.ACTION_SEND) {
            val texto = intent.getStringExtra(android.content.Intent.EXTRA_TEXT) ?: return
            logica.pegarRespuesta(texto)
        }
    }
}

@Composable
fun App(l: Logica, actualizador: Actualizador, lifecycle: Lifecycle) {
    val ctx = LocalContext.current
    val camara = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok) l.fotoTomada()
    }
    fun abrirCamara() {
        val u = FileProvider.getUriForFile(ctx, "com.agricola.hojas.fotos", l.archivoFoto())
        camara.launch(u)
    }
    // Al abrir la app (con la configuración lista) se activa la cámara de una vez.
    var primeraVez by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(l.pantalla) {
        primeraVez = false
    }

    androidx.activity.compose.BackHandler(enabled = l.puedeVolver()) { l.volver() }
    if (l.pantalla in setOf(Pantalla.INICIO, Pantalla.CONFIG, Pantalla.LISTO)) {
        AvisoActualizacion(actualizador, lifecycle)
    }
    Column(Modifier.fillMaxSize()) {
        BarraSuperior(l)
        val paso = pasoActual(l)
        if (paso > 0) Progreso(paso)
        Box(Modifier.weight(1f).navigationBarsPadding().imePadding()) {
            when (l.pantalla) {
                Pantalla.CONFIG -> Config(l, actualizador)
                Pantalla.INICIO -> Inicio(l, ::abrirCamara)
                Pantalla.ANALIZANDO, Pantalla.ENVIANDO -> Cargando(l)
                Pantalla.DIAS -> ElegirDias(l)
                Pantalla.HISTORICO -> Historico(l)
                Pantalla.SALAS -> EstadoSalas(l)
                Pantalla.MARCAR -> Marcar(l)
                Pantalla.REVISION -> Revision(l)
                Pantalla.LISTO -> Listo(l, ::abrirCamara)
                Pantalla.ERROR -> ErrorPantalla(l)
            }
        }
    }
}

// ---------- Barra superior ----------
@Composable
fun BarraSuperior(l: Logica) {
    Column(Modifier.fillMaxWidth().background(C.Tarjeta).statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (l.puedeVolver()) {
                Box(
                    Modifier.size(48.dp).clip(CircleShape).background(C.VerdeSuave).clickable { l.volver() },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Filled.ArrowBack, "Atrás", tint = C.VerdeOscuro) }
                Spacer(Modifier.width(12.dp))
            }
            Box(
                Modifier.size(46.dp).clip(RoundedCornerShape(14.dp))
                    .background(Brush.linearGradient(listOf(C.VerdeOscuro, C.Verde, C.Lima))),
                contentAlignment = Alignment.Center,
            ) { Icon(Iconos.Termometro, null, tint = Color.White, modifier = Modifier.size(28.dp)) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("RAAT", color = C.VerdeOscuro, fontSize = 22.sp, fontWeight = FontWeight.Black, letterSpacing = 3.sp, maxLines = 1)
                Text(
                    "Registro Administrativo Automático de Temperaturas", color = C.Gris,
                    fontSize = 12.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
            if (l.pantalla == Pantalla.INICIO) {
                BotonIcono(Iconos.Sala, "Estado de las salas") { l.abrirEstadoSalas() }
                Spacer(Modifier.width(8.dp))
                BotonIcono(Iconos.Historico, "Histórico") { l.pantalla = Pantalla.HISTORICO }
                Spacer(Modifier.width(8.dp))
                BotonIcono(Icons.Filled.Settings, "Configuración") { l.pantalla = Pantalla.CONFIG }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(C.Linea))
    }
}

@Composable
fun BotonIcono(icono: androidx.compose.ui.graphics.vector.ImageVector, desc: String, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).background(C.Fondo).clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) { Icon(icono, desc, tint = C.VerdeOscuro) }
}

/** Paso del registro en el que va el operario (0 = no se muestra). */
fun pasoActual(l: Logica): Int = when (l.pantalla) {
    Pantalla.DIAS, Pantalla.MARCAR -> 1
    Pantalla.ANALIZANDO -> if (l.modoChatGPT || l.fotoHoja != null) 1 else 0
    Pantalla.REVISION -> 2
    Pantalla.ENVIANDO -> 3
    Pantalla.LISTO -> 4
    else -> 0
}

/** Progreso del registro, dentro del contenido: Respuesta → Revisar → Enviar. */
@Composable
fun Progreso(actual: Int) {
    val pasos = listOf("Respuesta de ChatGPT", "Revisar", "Enviar a SIIADA")
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp)
            .clip(RoundedCornerShape(18.dp)).background(C.Tarjeta).border(1.dp, C.Linea, RoundedCornerShape(18.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        pasos.forEachIndexed { i, t ->
            val n = i + 1
            val hecho = n < actual
            val activo = n == actual
            Box(
                Modifier.size(30.dp).clip(CircleShape).background(if (hecho || activo) C.Verde else C.Fondo)
                    .border(if (hecho || activo) 0.dp else 1.5.dp, C.Linea, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (hecho) Icon(Icons.Filled.Check, null, tint = Color.White, modifier = Modifier.size(18.dp))
                else Text("$n", color = if (activo) Color.White else C.Gris, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
            Spacer(Modifier.width(8.dp))
            Text(
                t, fontSize = 14.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                fontWeight = if (activo) FontWeight.Bold else FontWeight.Medium,
                color = if (activo) C.VerdeOscuro else if (hecho) C.Texto else C.Gris,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (i < pasos.size - 1) {
                Box(Modifier.padding(horizontal = 8.dp).weight(0.25f).height(2.dp).background(if (hecho) C.Verde else C.Linea))
            }
        }
    }
}

// ---------- Elementos comunes ----------
@Composable
fun Tarjeta(modifier: Modifier = Modifier, borde: Color = C.Linea, fondo: Color = C.Tarjeta, contenido: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth()
            .shadow(2.dp, RoundedCornerShape(20.dp), clip = false, ambientColor = Color(0x22000000), spotColor = Color(0x22000000))
            .clip(RoundedCornerShape(20.dp)).background(fondo)
            .border(1.dp, borde, RoundedCornerShape(20.dp)).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = contenido,
    )
}

@Composable
fun BotonGrande(
    texto: String, modifier: Modifier = Modifier, enabled: Boolean = true,
    icono: androidx.compose.ui.graphics.vector.ImageVector? = null, onClick: () -> Unit,
) {
    Button(
        onClick = onClick, enabled = enabled,
        modifier = modifier.height(64.dp),
        shape = RoundedCornerShape(18.dp),
        colors = ButtonDefaults.buttonColors(containerColor = C.Verde),
        elevation = ButtonDefaults.buttonElevation(defaultElevation = 2.dp, pressedElevation = 0.dp),
    ) {
        if (icono != null) {
            Icon(icono, null, modifier = Modifier.size(26.dp))
            Spacer(Modifier.width(10.dp))
        }
        Text(texto, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun BotonSecundario(texto: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick, modifier = modifier.height(64.dp), shape = RoundedCornerShape(16.dp),
        border = androidx.compose.foundation.BorderStroke(1.5.dp, C.Linea),
    ) { Text(texto, fontSize = 18.sp, color = C.Texto) }
}

@Composable
fun Etiqueta(texto: String, color: Color, fondo: Color) {
    Text(
        texto, color = color, fontSize = 13.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(fondo).padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

// ---------- Configuración ----------
@Composable
fun Config(l: Logica, actualizador: Actualizador) {
    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
        Tarjeta(Modifier.widthIn(max = 640.dp).padding(24.dp)) {
            Text("Configuración", fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Text("Solo se hace una vez. Los datos quedan guardados en esta tablet.", color = C.Gris)
            Campo(l.servidor, { l.servidor = it }, "Servidor SIIADA")
            Text("En la finca: http://192.168.0.150  ·  Por Tailscale: http://100.98.168.27", fontSize = 13.sp, color = C.Gris)
            Campo(l.usuario, { l.usuario = it }, "Usuario del módulo Tablet")
            Campo(l.clave, { l.clave = it }, "Contraseña", oculto = true)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BotonSecundario("Probar conexión", Modifier.weight(1f)) { l.probarConexion() }
                BotonGrande("Guardar", Modifier.weight(1f), enabled = l.configCompleta()) { l.guardarConfig() }
            }
            if (l.mensaje.isNotBlank()) Text(l.mensaje, fontSize = 16.sp)
            AjustesActualizacion(actualizador)
        }
    }
}

@Composable
fun Campo(valor: String, cambio: (String) -> Unit, etiqueta: String, oculto: Boolean = false) {
    OutlinedTextField(
        valor, cambio, label = { Text(etiqueta) }, singleLine = true,
        shape = RoundedCornerShape(12.dp),
        visualTransformation = if (oculto) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        textStyle = TextStyle(fontSize = 18.sp),
        modifier = Modifier.fillMaxWidth(),
    )
}

// ---------- Inicio ----------
@Composable
fun Inicio(l: Logica, abrirCamara: () -> Unit) {
    val ctx = LocalContext.current
    var verPrompt by remember { mutableStateOf(false) }
    var copiado by remember { mutableStateOf(false) }
    fun portapapeles() = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
    fun copiarYAbrir() {
        portapapeles().setPrimaryClip(android.content.ClipData.newPlainText("Prompt RAAT", ChatGpt.promptMaestro))
        copiado = true
        // Abre la app de ChatGPT si está instalada; si no, la página web.
        val app = ctx.packageManager.getLaunchIntentForPackage("com.openai.chatgpt")
        runCatching {
            ctx.startActivity(app ?: android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://chatgpt.com")))
        }
    }
    val enFoco = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(enFoco) {
        if (enFoco) {
            val clip = runCatching { portapapeles().primaryClip }.getOrNull()
            val texto = if (clip != null && clip.itemCount > 0) clip.getItemAt(0).coerceToText(ctx).toString() else ""
            if (l.esRespuestaNueva(texto)) l.pegarRespuesta(texto)
        }
    }
    fun pegar() {
        val clip = portapapeles().primaryClip
        val texto = if (clip != null && clip.itemCount > 0) clip.getItemAt(0).coerceToText(ctx).toString() else ""
        if (texto.isBlank()) l.errorPegado = "No hay nada copiado. En ChatGPT toca \"Copiar\" en la respuesta y vuelve aquí." else l.pegarRespuesta(texto)
    }
    val historial = remember(l.pantalla) { l.memoria.historial() }
    val pendientes = historial.count { it.estado == Envios.PENDIENTE }
    val hoyTxt = java.time.LocalDate.now().toString()
    val enviadosHoy = historial.count { it.estado == Envios.ENVIADO && it.cuando.startsWith(hoyTxt) }
    val hora = java.time.LocalTime.now().hour
    val saludo = when { hora < 12 -> "Buenos días"; hora < 18 -> "Buenas tardes"; else -> "Buenas noches" }
    if (verPrompt) {
        AlertDialog(
            onDismissRequest = { verPrompt = false }, shape = RoundedCornerShape(24.dp),
            title = { Text("Prompt maestro", fontWeight = FontWeight.Bold) },
            text = { Text(ChatGpt.promptMaestro, fontSize = 13.sp, modifier = Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton(onClick = { verPrompt = false }) { Text("Cerrar", fontSize = 16.sp) } },
        )
    }
    Column(
        Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = 760.dp).fillMaxWidth().fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            // Tarjeta principal
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp))
                    .background(Brush.linearGradient(listOf(C.VerdeOscuro, C.Verde, C.Lima)))
                    .padding(24.dp),
            ) {
                Icon(
                    Iconos.Termometro, null, tint = Color.White.copy(alpha = 0.12f),
                    modifier = Modifier.size(150.dp).align(Alignment.TopEnd).offset(x = 30.dp, y = (-20).dp),
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(saludo, color = Color.White.copy(alpha = 0.85f), fontSize = 16.sp)
                    Text("Registrar hojas", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Black)
                    Text("Fotos en ChatGPT → revisar → SIIADA", color = Color.White.copy(alpha = 0.85f), fontSize = 16.sp)
                    Spacer(Modifier.height(6.dp))
                    Button(
                        onClick = { copiarYAbrir() }, modifier = Modifier.fillMaxWidth().height(60.dp),
                        shape = RoundedCornerShape(18.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = C.VerdeOscuro),
                    ) {
                        Icon(Iconos.Nota, null, modifier = Modifier.size(26.dp)); Spacer(Modifier.width(10.dp))
                        Text(if (copiado) "Prompt copiado · abrir ChatGPT" else "Copiar prompt y abrir ChatGPT", fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            // Accesos rápidos
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Indicador("Pendientes", pendientes.toString(), if (pendientes > 0) C.Naranja else C.Verde,
                    if (pendientes > 0) "se envían solos" else "todo al día", Modifier.weight(1f)) { l.pantalla = Pantalla.HISTORICO }
                Indicador("Enviados hoy", enviadosHoy.toString(), C.Verde, "ver histórico", Modifier.weight(1f)) { l.pantalla = Pantalla.HISTORICO }
                Indicador("Salas", "✓", C.Verde, "¿cuáles faltan?", Modifier.weight(1f)) { l.abrirEstadoSalas() }
            }
            if (l.errorPegado.isNotBlank()) Aviso(l.errorPegado, C.Rojo, C.RojoSuave)
            // Cómo funciona (ocupa el espacio que queda, sin scroll)
            Tarjeta(Modifier.weight(1f, fill = false)) {
                Text("Cómo funciona", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                PasoLinea("1", "Copia el prompt y abre ChatGPT", "Pega el prompt, adjunta las fotos (una o varias hojas) y envía.", true)
                PasoLinea("2", "Copia o comparte la respuesta", "Toca \"Copiar\" en el bloque de código y vuelve a RAAT: la app la detecta sola. O usa Compartir → RAAT.", true)
                PasoLinea("3", "Revisa y envía", "RAAT compara con SIIADA y muestra solo lo que falta.", false)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    BotonSecundario("Pegar a mano", Modifier.weight(1f)) { pegar() }
                    BotonSecundario("Ver prompt", Modifier.weight(1f)) { verPrompt = true }
                }

            }
        }
    }
}

@Composable
fun Indicador(titulo: String, valor: String, color: Color, pie: String, modifier: Modifier, onClick: () -> Unit) {
    Tarjeta(modifier.clickable { onClick() }) {
        Text(titulo, fontSize = 15.sp, color = C.Gris, fontWeight = FontWeight.Medium)
        Text(valor, fontSize = 34.sp, fontWeight = FontWeight.Black, color = color)
        Text(pie, fontSize = 13.sp, color = C.Gris)
    }
}

@Composable
fun PasoLinea(n: String, titulo: String, texto: String, conLinea: Boolean) {
    Row(Modifier.height(IntrinsicSize.Min)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(36.dp).clip(CircleShape).background(C.VerdeSuave), contentAlignment = Alignment.Center) {
                Text(n, color = C.Verde, fontWeight = FontWeight.Black, fontSize = 17.sp)
            }
            if (conLinea) Box(Modifier.width(2.dp).weight(1f).background(C.Linea))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.padding(bottom = 14.dp)) {
            Text(titulo, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text(texto, fontSize = 14.sp, color = C.Gris)
        }
    }
}

@Composable
fun PasoChatGpt(n: String, titulo: String, texto: String, accion: @Composable () -> Unit) {
    Tarjeta {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(C.Verde), contentAlignment = Alignment.Center) {
                Text(n, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 20.sp)
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Text(titulo, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Text(texto, fontSize = 15.sp, color = C.Gris)
            }
        }
        accion()
    }
}

@Composable
fun PasoAyuda(n: String, titulo: String, texto: String, modifier: Modifier) {
    Tarjeta(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(34.dp).clip(CircleShape).background(C.VerdeSuave), contentAlignment = Alignment.Center) {
                Text(n, color = C.Verde, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            }
            Spacer(Modifier.width(10.dp))
            Text(titulo, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        Text(texto, color = C.Gris, fontSize = 15.sp)
    }
}

// ---------- Cargando ----------
@Composable
fun Cargando(l: Logica) {
    // Mientras la IA lee o se envía, la pantalla no se apaga.
    val vista = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(Unit) { vista.keepScreenOn = true; onDispose { vista.keepScreenOn = false } }
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
    ) {
        CircularProgressIndicator(Modifier.size(72.dp), strokeWidth = 7.dp, color = C.Verde)
        Text(if (l.pantalla == Pantalla.ENVIANDO) "Enviando a SIIADA..." else l.mensaje, fontSize = 22.sp, fontWeight = FontWeight.Medium)
        if (l.pantalla == Pantalla.ANALIZANDO || l.pantalla == Pantalla.ENVIANDO) {
            Aviso("No salgas de RAAT ni cambies de app hasta que termine: Android puede cerrarla y se pierde la lectura.", C.Ambar, C.AmbarSuave)
        }
        l.bitacora.forEach { Text(it, fontSize = 16.sp, color = C.Verde) }
    }
}

// ---------- Estado de las salas ----------
@Composable
fun EstadoSalas(l: Logica) {
    var soloFaltantes by remember { mutableStateOf(false) }
    val hoy = l.hoy
    val total = l.estadoSalas.size
    val alDia = l.estadoSalas.count { it.alDia(hoy) }
    val fechas = (l.diasEstado - 1 downTo 0).map { hoy.minusDays(it.toLong()) }
    val lista = l.estadoSalas.filter { !soloFaltantes || !it.alDia(hoy) }
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Iconos.Sala, null, tint = C.Verde, modifier = Modifier.size(30.dp))
            Spacer(Modifier.width(10.dp))
            Text("Estado de las salas", fontSize = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            BotonIcono(Icons.Filled.Refresh, "Actualizar") { l.abrirEstadoSalas() }
        }
        Text("Consultado en SIIADA ahora mismo (la misma pantalla \"Hoy\" del módulo Tablet, solo lectura). Al día = mañana y tarde de los días anteriores y la mañana de hoy. Toca una sala para ver lo que SIIADA tiene registrado.", color = C.Gris, fontSize = 14.sp)
        when {
            l.cargandoSalas -> Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(color = C.Verde)
                    Text("Revisando las salas en SIIADA...", fontSize = 17.sp)
                }
            }
            l.errorSalas.isNotBlank() -> Aviso("No se pudo consultar SIIADA: ${l.errorSalas}", C.Rojo, C.RojoSuave)
            else -> {
                // Resumen
                Tarjeta {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text("$alDia", fontSize = 44.sp, fontWeight = FontWeight.Black, color = if (alDia == total) C.Verde else C.Naranja)
                        Text(" de $total salas al día", fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp))
                    }
                    LinearProgressIndicator(
                        progress = { if (total == 0) 0f else alDia.toFloat() / total },
                        modifier = Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(50)),
                        color = C.Verde, trackColor = C.Linea,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(soloFaltantes, { soloFaltantes = it }, colors = SwitchDefaults.colors(checkedTrackColor = C.Verde))
                        Spacer(Modifier.width(10.dp))
                        Text("Ver solo las que tienen faltantes", fontSize = 16.sp)
                    }
                }
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(lista) { e -> TarjetaEstadoSala(e, fechas, hoy) }
                }
            }
        }
    }
}

@Composable
fun TarjetaEstadoSala(e: EstadoSala, fechas: List<java.time.LocalDate>, hoy: java.time.LocalDate) {
    val ok = e.alDia(hoy)
    var abierta by remember { mutableStateOf(false) }
    fun nombreCorto(f: java.time.LocalDate) = f.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale("es", "CO")) + " %02d/%02d".format(f.dayOfMonth, f.monthValue)
    Tarjeta(Modifier.clickable { abierta = !abierta }, borde = if (ok) C.Linea else C.Naranja) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(CircleShape).background(if (ok) C.VerdeSuave else C.NaranjaSuave), contentAlignment = Alignment.Center) {
                Icon(if (ok) Icons.Filled.Check else Icons.Filled.Warning, null, tint = if (ok) C.Verde else C.Naranja)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(e.sala.nombreSala, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("Cultivo ${e.sala.cultivo}" + if (ok) " · al día" else " · faltan ${e.faltantes(hoy)} registro(s)", fontSize = 14.sp, color = if (ok) C.Gris else C.Naranja)
            }
        }
        if (!ok && e.error.isBlank()) {
            Text(
                "Falta: " + e.listaFaltantes(hoy).joinToString(", ") { (f, t) -> nombreCorto(f) + if (t == 1) " mañana" else " tarde" },
                fontSize = 15.sp, fontWeight = FontWeight.Medium, color = C.Naranja,
            )
        }
        if (e.error.isNotBlank()) {
            Text("No se pudo revisar: ${e.error}", fontSize = 13.sp, color = C.Rojo)
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                fechas.forEach { f ->
                    val t = e.dias[f] ?: (false to false)
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(C.Fondo).padding(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        val nombre = when (f) { hoy -> "Hoy"; hoy.minusDays(1) -> "Ayer"
                            else -> f.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale("es", "CO")).replaceFirstChar { it.uppercase() } }
                        Text("$nombre %02d/%02d".format(f.dayOfMonth, f.monthValue), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 4.dp)) {
                            PuntoTurno(Iconos.Sol, t.first, false)
                            PuntoTurno(Iconos.Luna, t.second, f == hoy)
                        }
                    }
                }
            }
            if (abierta) {
                Text("Lo que tiene SIIADA:", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = C.Gris)
                fechas.forEach { f ->
                    val d = e.detalle[f] ?: return@forEach
                    listOf(1 to "mañana", 3 to "tarde").forEach { (opc, nombre) ->
                        val v = d.turnos[opc] ?: emptyMap()
                        val vacio = d.turnoVacio(opc)
                        Text(
                            nombreCorto(f) + " " + nombre + ": " +
                                (if (vacio) "sin registro" else "C.S ${v["cs"].orEmpty().ifBlank { "—" }} · C.M ${v["cm"].orEmpty().ifBlank { "—" }} · C.I ${v["ci"].orEmpty().ifBlank { "—" }}") +
                                " · riego ${(if (opc == 1) d.r2Am else d.r2Pm).ifBlank { "—" }}",
                            fontSize = 14.sp, color = if (vacio && !(f == hoy && opc == 3)) C.Rojo else C.Texto,
                        )
                    }
                }
            } else {
                Text("Toca para ver el detalle", fontSize = 12.sp, color = C.Gris)
            }
        }
    }
}

/** Ícono de un turno: verde = registrado, rojo = falta, gris = todavía no toca (tarde de hoy). */
@Composable
fun PuntoTurno(icono: androidx.compose.ui.graphics.vector.ImageVector, registrado: Boolean, todaviaNo: Boolean) {
    val color = when { registrado -> C.Verde; todaviaNo -> C.Gris.copy(alpha = 0.5f); else -> C.Rojo }
    val fondo = when { registrado -> C.VerdeSuave; todaviaNo -> C.Linea; else -> C.RojoSuave }
    Box(Modifier.size(34.dp).clip(CircleShape).background(fondo), contentAlignment = Alignment.Center) {
        Icon(icono, null, tint = color, modifier = Modifier.size(20.dp))
    }
}

// ---------- Histórico ----------
@Composable
fun Historico(l: Logica) {
    val todos = remember { l.memoria.historial() }
    var filtro by remember { mutableStateOf<String?>(null) }
    val salas = remember(todos) { todos.map { it.sala }.distinct().sortedWith(compareBy({ it.length }, { it })) }
    val lista = todos.filter { filtro == null || it.sala == filtro }
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Iconos.Historico, null, tint = C.Verde, modifier = Modifier.size(30.dp))
            Spacer(Modifier.width(10.dp))
            Text("Histórico de envíos", fontSize = 26.sp, fontWeight = FontWeight.Bold)
        }
        Text("Todo lo que se ha enviado a SIIADA desde esta tablet, del más reciente al más antiguo.", color = C.Gris, fontSize = 15.sp)
        val pendientes = todos.count { it.estado == Envios.PENDIENTE }
        if (pendientes > 0) {
            Aviso("Hay $pendientes envío(s) pendiente(s). Se mandan solos cuando haya conexión.", C.Naranja, C.NaranjaSuave)
            BotonSecundario("Intentar enviar ahora", Modifier.fillMaxWidth()) { l.reintentarAhora() }
        }
        if (salas.isNotEmpty()) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(filtro == null, { filtro = null }, label = { Text("Todas", fontSize = 15.sp) })
                salas.forEach { s -> FilterChip(filtro == s, { filtro = s }, label = { Text(s, fontSize = 15.sp) }) }
            }
        }
        if (lista.isEmpty()) {
            Aviso("Todavía no hay envíos registrados en esta tablet.", C.Ambar, C.AmbarSuave)
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(lista) { e ->
                val colorEstado = when (e.estado) { Envios.ENVIADO -> C.Verde; Envios.PENDIENTE -> C.Naranja; else -> C.Rojo }
                Row(Modifier.height(IntrinsicSize.Min)) {
                    Column(Modifier.width(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.padding(top = 22.dp).size(14.dp).clip(CircleShape).background(colorEstado))
                        Box(Modifier.width(2.dp).weight(1f).background(C.Linea))
                    }
                    Spacer(Modifier.width(8.dp))
                Tarjeta(borde = if (e.estado == Envios.ERROR) C.Rojo else C.Linea) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(e.sala + if (e.cultivo.isNotBlank()) "  ·  cultivo ${e.cultivo}" else "", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            Text(e.cuando, fontSize = 14.sp, color = C.Gris)
                        }
                        when (e.estado) {
                            Envios.ENVIADO -> Etiqueta("ENVIADO", C.Verde, C.VerdeSuave)
                            Envios.PENDIENTE -> Etiqueta("PENDIENTE", C.Naranja, C.NaranjaSuave)
                            else -> Etiqueta("CON ERROR", C.Rojo, C.RojoSuave)
                        }
                    }
                    e.lineas.forEach { Text(it, fontSize = 15.sp) }
                    if (e.estado == Envios.PENDIENTE) Text("Se enviará solo cuando haya conexión con SIIADA.", fontSize = 14.sp, color = C.Naranja)
                    if (e.estado == Envios.ENVIADO && e.enviado.isNotBlank() && e.enviado.take(16) != e.cuando.take(16)) Text("Enviado: ${e.enviado}", fontSize = 13.sp, color = C.Gris)
                    if (e.estado != Envios.ENVIADO && e.error.isNotBlank()) Text("Último error: ${e.error}", fontSize = 13.sp, color = C.Rojo)
                }
                }
            }
        }
    }
}

// ---------- Elegir días ----------
@Composable
fun ElegirDias(l: Logica) {
    val opciones = l.opcionesDias()
    val n = l.diasElegidos.size
    BoxWithConstraints(Modifier.fillMaxSize().padding(16.dp)) {
        val vertical = maxWidth < 900.dp || maxHeight > maxWidth
        val porFila = if (vertical) 4 else 7
        val selector: @Composable () -> Unit = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (l.modoChatGPT) "¿Qué días subir a SIIADA?" else "¿Qué días quieres registrar?", fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Text(
                    if (l.modoChatGPT) "Estos son los días que ChatGPT leyó en la hoja (${l.lectura?.celda.orEmpty()}, cultivo ${l.lectura?.cultivo.orEmpty()}). Toca los que vas a subir."
                    else "Toca uno o varios días. La app los busca sola en la hoja.",
                    color = C.Gris, fontSize = 16.sp,
                )
                opciones.chunked(porFila).forEach { fila ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        fila.forEach { d -> OpcionDia(l, d, Modifier.weight(1f)) }
                        repeat(porFila - fila.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        val acciones: @Composable () -> Unit = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                BotonGrande(
                    (if (l.modoChatGPT) "Continuar con " else "Leer ") + (if (n == 1) "1 día" else "$n días"), Modifier.fillMaxWidth(),
                    enabled = n > 0, icono = Iconos.Termometro,
                ) { l.leerDias() }
                if (!l.modoChatGPT) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    BotonSecundario("Girar foto", Modifier.weight(1f)) { l.girarHoja() }
                    BotonSecundario("Otra foto", Modifier.weight(1f)) { l.nuevaHoja() }
                }
                if (!l.modoChatGPT) TextButton(onClick = { l.pantalla = Pantalla.MARCAR }, modifier = Modifier.fillMaxWidth()) {
                    Text("Si la app no encuentra un día, márcalo a mano", fontSize = 14.sp, color = C.Gris)
                }
            }
        }
        val foto: @Composable (Modifier) -> Unit = { mod ->
            val b = l.fotoHoja
            Box(mod.clip(RoundedCornerShape(18.dp)).background(Color(0xFF111611)), contentAlignment = Alignment.Center) {
                if (b != null) Image(remember(b) { b.asImageBitmap() }, "Hoja", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            }
        }
        if (l.modoChatGPT || l.fotoHoja == null) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                selector()
                acciones()
            }
        } else if (vertical) {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                selector()
                foto(Modifier.fillMaxWidth().weight(1f))
                acciones()
            }
        } else {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                foto(Modifier.weight(0.8f).fillMaxHeight())
                Column(Modifier.weight(1.2f).fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween) {
                    selector()
                    acciones()
                }
            }
        }
    }
}

@Composable
fun OpcionDia(l: Logica, d: java.time.LocalDate, modifier: Modifier) {
    val elegido = d in l.diasElegidos
    val nombre = d.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale("es", "CO")).replaceFirstChar { it.uppercase() }
    val etiqueta = when (d) { l.hoy -> "Hoy"; l.hoy.minusDays(1) -> "Ayer"; else -> "" }
    Column(
        modifier.height(104.dp).clip(RoundedCornerShape(18.dp))
            .background(if (elegido) C.Verde else C.Tarjeta)
            .border(2.dp, if (elegido) C.Verde else C.Linea, RoundedCornerShape(18.dp))
            .clickable { l.alternarDia(d) }.padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(Modifier.size(24.dp).clip(CircleShape).background(if (elegido) Color.White else C.Fondo)
            .border(2.dp, if (elegido) Color.White else C.Linea, CircleShape), contentAlignment = Alignment.Center) {
            if (elegido) Icon(Icons.Filled.Check, null, tint = C.Verde, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.height(4.dp))
        Text(nombre, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = if (elegido) Color.White else C.Texto, maxLines = 1)
        Text(
            "%02d/%02d".format(d.dayOfMonth, d.monthValue) + if (etiqueta.isNotBlank()) " · $etiqueta" else "",
            fontSize = 13.sp, color = if (elegido) Color.White.copy(alpha = 0.85f) else C.Gris, maxLines = 1,
        )
    }
}

// ---------- Marcar renglones ----------
@Composable
fun Marcar(l: Logica) {
    val bmp = l.fotoHoja ?: return
    val imagen = remember(bmp) { bmp.asImageBitmap() }
    // La selección se guarda en coordenadas de la foto (0..1): no se pierde al ampliar.
    var selIni by remember(bmp) { mutableStateOf<Offset?>(null) }
    var selFin by remember(bmp) { mutableStateOf<Offset?>(null) }
    var escala by remember(bmp) { mutableFloatStateOf(1f) }
    var mover by remember(bmp) { mutableStateOf(Offset.Zero) }
    var tam by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }

    val esc = if (tam.width == 0) 1f else minOf(tam.width.toFloat() / bmp.width, tam.height.toFloat() / bmp.height)
    val anchoFoto = bmp.width * esc
    val altoFoto = bmp.height * esc
    val dx = (tam.width - anchoFoto) / 2f
    val dy = (tam.height - altoFoto) / 2f
    val centro = Offset(tam.width / 2f, tam.height / 2f)
    fun aFoto(p: Offset): Offset {
        val q = (p - centro - mover) / escala + centro
        return Offset(((q.x - dx) / anchoFoto).coerceIn(0f, 1f), ((q.y - dy) / altoFoto).coerceIn(0f, 1f))
    }
    fun aPantalla(n: Offset): Offset {
        val q = Offset(dx + n.x * anchoFoto, dy + n.y * altoFoto)
        return (q - centro) * escala + centro + mover
    }

    val panelFoto: @Composable (Modifier) -> Unit = { mod ->
        Box(
            mod.clip(RoundedCornerShape(18.dp)).background(Color(0xFF111611))
                .onSizeChanged { tam = it }
                .pointerInput(bmp) {
                    awaitEachGesture {
                        val primero = awaitFirstDown()
                        val antesIni = selIni
                        val antesFin = selFin
                        var dosDedos = false
                        selIni = aFoto(primero.position)
                        selFin = selIni
                        do {
                            val ev = awaitPointerEvent()
                            val activos = ev.changes.filter { it.pressed }
                            if (activos.size >= 2) {
                                if (!dosDedos) { dosDedos = true; selIni = antesIni; selFin = antesFin }
                                escala = (escala * ev.calculateZoom()).coerceIn(1f, 5f)
                                mover += ev.calculatePan()
                                ev.changes.forEach { it.consume() }
                            } else if (!dosDedos && activos.size == 1) {
                                selFin = aFoto(activos[0].position)
                                activos[0].consume()
                            }
                        } while (ev.changes.any { it.pressed })
                    }
                },
        ) {
            Image(
                imagen, "Hoja", contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    scaleX = escala; scaleY = escala; translationX = mover.x; translationY = mover.y
                },
            )
            val a = selIni; val b = selFin
            if (a != null && b != null) {
                Canvas(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }) {
                    val pa = aPantalla(a); val pb = aPantalla(b)
                    val tl = Offset(minOf(pa.x, pb.x), minOf(pa.y, pb.y))
                    val sz = androidx.compose.ui.geometry.Size(kotlin.math.abs(pb.x - pa.x), kotlin.math.abs(pb.y - pa.y))
                    drawRect(Color.Black.copy(alpha = 0.45f))
                    drawRect(Color.Transparent, tl, sz, blendMode = androidx.compose.ui.graphics.BlendMode.Clear)
                    drawRect(C.Ambar, tl, sz, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 6f))
                }
            }
            Text(
                "Un dedo: marcar  ·  Dos dedos: ampliar",
                color = Color.White, fontSize = 13.sp,
                modifier = Modifier.align(Alignment.BottomCenter).padding(10.dp)
                    .clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }
    }

    val a = selIni; val b = selFin
    val marcado = a != null && b != null && kotlin.math.abs(b.x - a.x) > 0.05f && kotlin.math.abs(b.y - a.y) > 0.01f
    val leer = { l.leer(a!!.x, a.y, b!!.x, b.y) }
    val girar = { selIni = null; selFin = null; escala = 1f; mover = Offset.Zero; l.girarHoja() }

    BoxWithConstraints(Modifier.fillMaxSize().padding(12.dp)) {
        val vertical = maxWidth < 900.dp || maxHeight > maxWidth
        if (vertical) {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Arrastra el dedo sobre los renglones de AYER y HOY (de la fecha a las observaciones). Si la hoja está de lado, toca Girar.",
                    fontSize = 16.sp, modifier = Modifier.fillMaxWidth(),
                )
                panelFoto(Modifier.fillMaxWidth().weight(1f))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    BotonSecundario("Girar", Modifier.weight(1f)) { girar() }
                    BotonSecundario("Otra foto", Modifier.weight(1f)) { l.nuevaHoja() }
                }
                BotonGrande("Leer renglones", Modifier.fillMaxWidth(), enabled = marcado, icono = Iconos.Termometro) { leer() }
                TextButton(onClick = { l.leer(0f, 0f, 1f, 1f) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Leer la hoja completa (menos preciso)", fontSize = 15.sp, color = C.Gris)
                }
            }
        } else {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                panelFoto(Modifier.weight(1f).fillMaxHeight())
                Column(Modifier.width(320.dp).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Tarjeta {
                        Text("Marca los renglones", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        PasoMarcar("1", "Si la hoja está de lado, toca Girar hasta que se lea derecha.")
                        PasoMarcar("2", "Arrastra el dedo sobre los renglones de AYER y HOY: desde la fecha hasta las observaciones.")
                        PasoMarcar("3", "Toca Leer renglones.")
                    }
                    BotonSecundario("Girar hoja", Modifier.fillMaxWidth()) { girar() }
                    BotonGrande("Leer renglones", Modifier.fillMaxWidth(), enabled = marcado, icono = Iconos.Termometro) { leer() }
                    TextButton(onClick = { l.leer(0f, 0f, 1f, 1f) }, modifier = Modifier.fillMaxWidth()) {
                        Text("Leer la hoja completa (menos preciso)", fontSize = 15.sp, color = C.Gris)
                    }
                    BotonSecundario("Tomar otra foto", Modifier.fillMaxWidth()) { l.nuevaHoja() }
                }
            }
        }
    }
}

@Composable
fun PasoMarcar(n: String, texto: String) {
    Row(verticalAlignment = Alignment.Top) {
        Box(Modifier.size(30.dp).clip(CircleShape).background(C.VerdeSuave), contentAlignment = Alignment.Center) {
            Text(n, color = C.Verde, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(10.dp))
        Text(texto, fontSize = 16.sp)
    }
}

// ---------- Revisión ----------
@Composable
fun FotoZoom(l: Logica, modifier: Modifier) {
    var verHoja by remember { mutableStateOf(false) }
    val bmp = (if (verHoja) l.fotoHoja else l.foto) ?: l.fotoHoja ?: return
    var escala by remember { mutableFloatStateOf(1f) }
    var desplazamiento by remember { mutableStateOf(Offset.Zero) }
    var giro by remember { mutableFloatStateOf(0f) }
    val estado = rememberTransformableState { z, pan, _ ->
        escala = (escala * z).coerceIn(1f, 6f)
        desplazamiento += pan
    }
    Box(modifier.clip(RoundedCornerShape(18.dp)).clipToBounds().background(Color(0xFF111611))) {
        Image(
            bmp.asImageBitmap(), contentDescription = "Foto de la hoja",
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().transformable(estado).graphicsLayer {
                scaleX = escala; scaleY = escala
                translationX = desplazamiento.x; translationY = desplazamiento.y
                rotationZ = giro
            },
        )
        Row(Modifier.align(Alignment.TopEnd).padding(10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { giro = (giro + 90f) % 360f }) { Icon(Icons.Filled.Refresh, "Girar") }
            FilledTonalButton(onClick = { verHoja = !verHoja; escala = 1f; desplazamiento = Offset.Zero }) {
                Text(if (verHoja) "Renglones" else "Hoja completa", maxLines = 1)
            }
        }
        Text(
            "Pellizca con dos dedos para ampliar",
            color = Color.White, fontSize = 13.sp,
            modifier = Modifier.align(Alignment.BottomCenter).padding(10.dp)
                .clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.5f)).padding(horizontal = 12.dp, vertical = 4.dp),
        )
    }
}

@Composable
fun Revision(l: Logica) {
    var confirmar by remember { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxSize().padding(12.dp)) {
    val vertical = maxWidth < 900.dp || maxHeight > maxWidth
    val contenido: @Composable (Modifier) -> Unit = { mod -> Column(mod) {
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (l.tanda.size > 1) item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Etiqueta("HOJA ${l.indiceTanda + 1} DE ${l.tanda.size}", C.Verde, C.VerdeSuave)
                        Spacer(Modifier.weight(1f))
                        if (l.haySiguiente()) TextButton(onClick = { l.siguienteHoja() }) { Text("Saltar esta hoja", fontSize = 15.sp) }
                    }
                }
                item { EncabezadoSala(l) }
                if (l.sala != null && l.secciones.isEmpty() && !l.modoChatGPT) {
                    item {
                        Tarjeta(borde = C.Ambar, fondo = C.AmbarSuave) {
                            Text("No encontré en la hoja las fechas de ayer ni de hoy.", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                            Text("Revisa que la fecha de arriba sea la correcta o toma la foto otra vez.", color = C.Gris)
                        }
                    }
                }
                item { TablaEnvio(l) }
                if (l.modoChatGPT) item {
                    TextButton(onClick = { l.pantalla = Pantalla.DIAS }) {
                        Text("Días incluidos: " + l.diasElegidos.sorted().joinToString(", ") { "%02d/%02d".format(it.dayOfMonth, it.monthValue) } + " · Cambiar días", fontSize = 15.sp)
                    }
                }
                items(l.dias) { TarjetaDia(l, it) }
                item { Spacer(Modifier.height(8.dp)) }
            }
            // Barra de acciones siempre visible
            Column(
                Modifier.fillMaxWidth()
                    .shadow(10.dp, RoundedCornerShape(22.dp), clip = false)
                    .clip(RoundedCornerShape(22.dp)).background(C.Tarjeta)
                    .border(1.dp, C.Linea, RoundedCornerShape(22.dp)).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (l.errorRiegos().isNotBlank()) {
                    Aviso(l.errorRiegos(), C.Ambar, C.AmbarSuave)
                } else if (l.hayErrores()) {
                    Aviso("Hay números en rojo que no pueden ser correctos. Corrígelos para poder enviar.", C.Rojo, C.RojoSuave)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    BotonSecundario("Descartar", Modifier.weight(1f)) { l.nuevaHoja() }
                    val sinAlertas = l.alertas().isEmpty()
                    BotonGrande(
                        if (sinAlertas) "Todo bien, enviar" else "Revisar y enviar", Modifier.weight(2f), icono = Iconos.Enviar,
                        enabled = l.puedeEnviar(),
                    ) { if (sinAlertas) l.enviar() else confirmar = true }
                }
            }
    } }
    if (l.foto == null && l.fotoHoja == null) {
        contenido(Modifier.fillMaxSize())
    } else if (vertical) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            FotoZoom(l, Modifier.fillMaxWidth().weight(0.75f))
            contenido(Modifier.fillMaxWidth().weight(1.25f))
        }
    } else {
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            FotoZoom(l, Modifier.weight(1f).fillMaxHeight())
            contenido(Modifier.weight(1.2f).fillMaxHeight())
        }
    }
    }
    if (confirmar) Confirmacion(l) { confirmar = false }
}

@Composable
fun Aviso(texto: String, color: Color, fondo: Color) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(fondo).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Warning, null, tint = color)
        Spacer(Modifier.width(10.dp))
        Text(texto, color = C.Texto, fontSize = 15.sp)
    }
}

@Composable
fun EncabezadoSala(l: Logica) {
    var abierto by remember { mutableStateOf(false) }
    val lec = l.lectura
    Tarjeta {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(56.dp).clip(RoundedCornerShape(16.dp)).background(C.VerdeSuave), contentAlignment = Alignment.Center) {
                Icon(Iconos.Sala, null, tint = C.Verde, modifier = Modifier.size(32.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("SALA", color = C.Gris, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                Text(l.sala?.nombreSala ?: "Elige la sala", fontSize = 32.sp, fontWeight = FontWeight.Black, color = C.Verde)
                Text(
                    (l.sala?.let { "Cultivo ${it.cultivo}  ·  " } ?: "") +
                        "En la hoja: celda ${lec?.celda.orEmpty().ifBlank { "?" }}, cultivo ${lec?.cultivo.orEmpty().ifBlank { "?" }}",
                    color = C.Gris, fontSize = 15.sp,
                )
            }
            Box {
                FilledTonalButton(onClick = { abierto = true }, modifier = Modifier.height(52.dp)) { Text("Cambiar sala", fontSize = 16.sp) }
                DropdownMenu(abierto, { abierto = false }) {
                    l.salas.forEach { s ->
                        DropdownMenuItem(
                            text = { Text("${s.nombreSala}   ·   cultivo ${s.cultivo}", fontSize = 18.sp) },
                            onClick = { abierto = false; l.cambiarSala(s) },
                        )
                    }
                }
            }
        }
        // Corregir a mano el número de cultivo que leyó la IA
        var cultivoTxt by remember(lec?.cultivo) { mutableStateOf(lec?.cultivo.orEmpty()) }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Cultivo en la hoja:", fontSize = 16.sp, color = C.Gris)
            androidx.compose.foundation.text.BasicTextField(
                value = cultivoTxt, onValueChange = { cultivoTxt = it.filter { c -> c.isDigit() }.take(6) },
                singleLine = true,
                textStyle = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, color = C.Texto),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.width(110.dp).height(48.dp).clip(RoundedCornerShape(10.dp)).background(Color.White)
                    .border(1.5.dp, C.Linea, RoundedCornerShape(10.dp)),
                decorationBox = { campo -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { campo() } },
            )
            if (cultivoTxt.isNotBlank() && cultivoTxt != lec?.cultivo) {
                Button(
                    onClick = { l.corregirCultivo(cultivoTxt) }, shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = C.Verde), modifier = Modifier.height(48.dp),
                ) { Text("Corregir y recordar", fontSize = 15.sp) }
            }
        }
        if (l.avisoSala.isNotBlank()) {
            Aviso(l.avisoSala, C.Naranja, C.NaranjaSuave)
            if (l.sala != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { l.confirmarSala() }, shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = C.Verde), modifier = Modifier.height(52.dp),
                    ) {
                        Icon(Icons.Filled.Check, null); Spacer(Modifier.width(8.dp))
                        Text("Sí, es ${l.sala?.nombreSala} (recordar)", fontSize = 16.sp)
                    }
                }
                Text("La app lo recordará y no volverá a avisar por esta sala.", fontSize = 13.sp, color = C.Gris)
            }
        }
    }
}

// ---------- Tabla única de vista previa ----------
@Composable
fun TablaEnvio(l: Logica) {
    val cols = l.columnas
    Tarjeta(borde = C.Verde) {
        Text("Vista previa: esto se enviará a SIIADA", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text("Toca un número para corregirlo. En gris, lo que SIIADA tiene ahora. El riego y las observaciones van abajo, por día.", color = C.Gris, fontSize = 14.sp)
        if (l.secciones.isEmpty()) {
            Aviso("Las temperaturas de la hoja ya están en SIIADA. Revisa abajo el riego y las observaciones de cada día.", C.Verde, C.VerdeSuave)
            return@Tarjeta
        }
        // Encabezado de columnas
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Turno", Modifier.weight(1.5f), color = C.Gris, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            cols.forEach { c ->
                Text(ETIQUETAS[c]!!.replace(" (Día)", ""), Modifier.weight(1f), color = C.Gris, fontSize = 13.sp,
                    fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 1)
            }
            Text("Enviar", Modifier.width(64.dp), color = C.Gris, fontSize = 13.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        }
        HorizontalDivider(color = C.Linea)
        l.secciones.forEach { s ->
            FilaEnvio(l, s, cols)
            HorizontalDivider(color = C.Linea)
        }
        // Avisos de los turnos que se van a enviar
        l.secciones.filter { it.enviar }.forEach { s ->
            cols.map { it to s.revision(it) }.filter { it.second.motivo.isNotBlank() }.forEach { (c, r) ->
                val (col, fon) = if (r.nivel == Nivel.DUDA) C.Ambar to C.AmbarSuave else C.Rojo to C.RojoSuave
                Aviso("${nombreCorto(l, s)} · ${ETIQUETAS[c]}: ${r.motivo}", col, fon)
            }
        }
    }
}

fun nombreCorto(l: Logica, s: Seccion) =
    s.fecha.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale("es", "CO")).replaceFirstChar { it.uppercase() } +
        " " + (if (s.opc == 1) "mañana" else "tarde")

@Composable
fun FilaEnvio(l: Logica, s: Seccion, cols: List<String>) {
    val apagada = !s.enviar
    Row(
        Modifier.fillMaxWidth().graphicsLayer { alpha = if (apagada) 0.55f else 1f }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1.5f).padding(end = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (s.opc == 1) Iconos.Sol else Iconos.Luna, null,
                    tint = if (s.opc == 1) C.Ambar else Color(0xFF3F4A8A), modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(nombreCorto(l, s), fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1)
            }
            Text("%02d/%02d".format(s.fecha.dayOfMonth, s.fecha.monthValue), fontSize = 12.sp, color = C.Gris)
            when (s.etiqueta) {
                "FALTA" -> Etiqueta("FALTA", C.Naranja, C.NaranjaSuave)
                "NUEVO" -> Etiqueta("NUEVO", C.Verde, C.VerdeSuave)
                else -> Etiqueta("CAMBIA", C.Gris, Color(0xFFEEF0EC))
            }
        }
        cols.forEach { c -> CeldaTabla(s, c, Modifier.weight(1f).padding(horizontal = 3.dp)) }
        Box(Modifier.width(64.dp), contentAlignment = Alignment.Center) {
            Checkbox(s.enviar, { s.enviar = it }, colors = CheckboxDefaults.colors(checkedColor = C.Verde))
        }
    }
}

@Composable
fun CeldaTabla(s: Seccion, campo: String, modifier: Modifier) {
    val r = s.revision(campo)
    val (borde, fondo) = when (r.nivel) {
        Nivel.OK -> C.Linea to C.Tarjeta
        Nivel.DUDA -> C.Ambar to C.AmbarSuave
        else -> C.Rojo to C.RojoSuave
    }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        androidx.compose.foundation.text.BasicTextField(
            value = s.valores[campo] ?: "",
            onValueChange = { s.valores[campo] = it.replace(",", ".") },
            singleLine = true,
            textStyle = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, color = C.Texto),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(10.dp)).background(fondo)
                .border(if (r.nivel == Nivel.OK) 1.dp else 2.dp, borde, RoundedCornerShape(10.dp)),
            decorationBox = { campoTexto ->
                Box(Modifier.fillMaxSize().padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
                    if ((s.valores[campo] ?: "").isEmpty()) Text("—", color = C.Linea, fontSize = 20.sp)
                    campoTexto()
                }
            },
        )
        val actual = s.enSiiada[campo].orEmpty()
        if (actual.isNotBlank()) {
            Text("SIIADA: $actual", fontSize = 11.sp, color = C.Gris, maxLines = 1)
        }
    }
}

@Composable
fun TarjetaTurno(s: Seccion) {
    val (borde, fondo) = when {
        !s.enviar -> C.Linea to Color(0xFFFAFBF9)
        s.pendiente -> C.Naranja to C.Tarjeta
        else -> C.Verde to C.Tarjeta
    }
    Tarjeta(borde = borde, fondo = fondo) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(if (s.opc == 1) C.AmbarSuave else Color(0xFFE6E9F5)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (s.opc == 1) Iconos.Sol else Iconos.Luna, if (s.opc == 1) "Mañana" else "Tarde",
                    tint = if (s.opc == 1) C.Ambar else Color(0xFF3F4A8A), modifier = Modifier.size(26.dp),
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(s.titulo, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                    when {
                        s.pendiente -> Etiqueta("FALTA EN SIIADA", C.Naranja, C.NaranjaSuave)
                        s.yaEnSiiada -> Etiqueta("YA ESTÁ EN SIIADA", C.Gris, Color(0xFFEEF0EC))
                        else -> Etiqueta("NUEVO", C.Verde, C.VerdeSuave)
                    }
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Switch(
                    s.enviar, { s.enviar = it },
                    colors = SwitchDefaults.colors(checkedTrackColor = C.Verde),
                )
                Text(if (s.enviar) "Enviar" else "No enviar", fontSize = 13.sp, color = C.Gris)
            }
        }
        if (s.yaEnSiiada) {
            Text(
                "En SIIADA hoy dice: " + listOf("cs", "cm", "ci").joinToString("  ·  ") { "${ETIQUETAS[it]} ${s.enSiiada[it].orEmpty().ifBlank { "-" }}" } +
                    (if (s.enviar) ".  Al enviar, se reemplaza." else ""),
                color = C.Gris, fontSize = 14.sp,
            )
        }
        if (s.enviar || !s.yaEnSiiada) {
            // 2 filas de 3 casillas grandes: más fácil de tocar y de leer
            CAMPOS.chunked(3).forEach { fila ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    fila.forEach { c -> Casilla(s, c, Modifier.weight(1f)) }
                }
            }
            CAMPOS.map { it to s.revision(it) }.filter { it.second.motivo.isNotBlank() }.forEach { (c, r) ->
                val (col, fon) = when (r.nivel) {
                    Nivel.ERROR -> C.Rojo to C.RojoSuave
                    Nivel.ALERTA -> C.Rojo to C.RojoSuave
                    else -> C.Ambar to C.AmbarSuave
                }
                Aviso("${ETIQUETAS[c]}: ${r.motivo}", col, fon)
            }
        }
    }
}

@Composable
fun Casilla(s: Seccion, campo: String, modifier: Modifier) {
    val r = s.revision(campo)
    val (borde, fondo) = when (r.nivel) {
        Nivel.OK -> C.Linea to C.Tarjeta
        Nivel.DUDA -> C.Ambar to C.AmbarSuave
        Nivel.ALERTA -> C.Rojo to C.RojoSuave
        Nivel.ERROR -> C.Rojo to C.RojoSuave
    }
    Column(modifier) {
        Text(ETIQUETAS[campo] ?: campo, fontSize = 14.sp, color = C.Gris, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 4.dp, bottom = 2.dp))
        OutlinedTextField(
            value = s.valores[campo] ?: "",
            onValueChange = { s.valores[campo] = it.replace(",", ".") },
            singleLine = true,
            placeholder = { Text("—", fontSize = 22.sp, color = C.Linea, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) },
            textStyle = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = fondo, unfocusedContainerColor = fondo,
                unfocusedBorderColor = borde, focusedBorderColor = if (r.nivel == Nivel.OK) C.Verde else borde,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
fun TarjetaDia(l: Logica, d: DiaRevision) {
    val conDatos = d.obsHoja.isNotBlank() || d.obsExistente.isNotBlank() || d.riegos.isNotEmpty() || d.reiniciar != d.siiada.reiniciar
    if (!conDatos) return
    Tarjeta(fondo = C.VerdeSuave, borde = C.VerdeSuave) {
        Text(l.nombreDia(d.fecha), fontWeight = FontWeight.Black, fontSize = 18.sp, color = C.VerdeOscuro)

        // ----- Riego (R2): siempre se elige si es de mañana o de tarde -----
        if (d.riegos.isNotEmpty() || d.siiada.r2Am.isNotBlank() || d.siiada.r2Pm.isNotBlank()) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.White).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Riego (R2, columna Día)", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text("En SIIADA: mañana ${d.siiada.r2Am.ifBlank { "—" }} · tarde ${d.siiada.r2Pm.ifBlank { "—" }}", fontSize = 14.sp, color = C.Gris)
                if (d.riegoRepetido) Aviso("ChatGPT puso el mismo riego en mañana y tarde. Elige a cuál franja corresponde.", C.Ambar, C.AmbarSuave)
                if (d.riegos.isEmpty()) Text("La hoja no trae riego para este día.", fontSize = 14.sp, color = C.Gris)
                d.riegos.forEach { r -> FilaRiego(r) }
            }
        }

        // ----- Observación: lo que ya está en SIIADA no se vuelve a mandar -----
        if (d.obsExistente.isNotBlank() || d.obsHoja.isNotBlank()) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.White).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Iconos.Nota, null, tint = C.Verde)
                    Spacer(Modifier.width(8.dp))
                    Text("Observaciones", fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.weight(1f))
                    Text(if (d.enviarComentario) "Agregar" else "No agregar", fontSize = 13.sp, color = C.Gris)
                    Spacer(Modifier.width(6.dp))
                    Switch(d.enviarComentario, { d.enviarComentario = it }, colors = SwitchDefaults.colors(checkedTrackColor = C.Verde))
                }
                if (d.obsExistente.isNotBlank()) {
                    Text("Ya registrado en SIIADA (no se vuelve a enviar):", fontSize = 13.sp, color = C.Gris)
                    Text(d.obsExistente, fontSize = 15.sp, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(C.Fondo).padding(10.dp))
                }
                if (d.obsExistente.isNotBlank() && d.obsHoja.isNotBlank() && d.comentario.isBlank())
                    Text("Lo que dice la hoja ya está en SIIADA.", fontSize = 13.sp, color = C.Verde)
                if (d.enviarComentario) OutlinedTextField(
                    d.comentario, { d.comentario = it }, modifier = Modifier.fillMaxWidth(), minLines = 2,
                    label = { Text(if (d.obsExistente.isBlank()) "Observación" else "Agregar a la observación") },
                    textStyle = TextStyle(fontSize = 17.sp), shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = Color.White, unfocusedContainerColor = Color.White),
                )
            }
        }

        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color.White)
                .clickable { d.reiniciar = !d.reiniciar }.padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Switch(d.reiniciar, { d.reiniciar = it }, colors = SwitchDefaults.colors(checkedTrackColor = C.Verde))
            Spacer(Modifier.width(12.dp))
            Icon(Iconos.Escoba, null, tint = C.Verde, modifier = Modifier.size(26.dp))
            Spacer(Modifier.width(10.dp))
            Column {
                Text("Limpieza: reiniciar conteo de riego", fontSize = 16.sp, fontWeight = FontWeight.Medium)
                if (d.limpiezaEnHoja) Text("La hoja dice \"Limpieza\"", fontSize = 13.sp, color = C.Verde)
            }
        }
    }
}

/** Un riego: valor editable + Mañana / Tarde / No enviar. */
@Composable
fun FilaRiego(r: RiegoHoja) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        androidx.compose.foundation.text.BasicTextField(
            value = r.valor, onValueChange = { r.valor = it.replace(",", ".") }, singleLine = true,
            textStyle = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, color = C.Texto),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.width(100.dp).height(54.dp).clip(RoundedCornerShape(10.dp)).background(C.Fondo)
                .border(if (r.turno == null) 2.dp else 1.dp, if (r.turno == null) C.Ambar else C.Linea, RoundedCornerShape(10.dp)),
            decorationBox = { campo -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { campo() } },
        )
        listOf(1 to "Mañana", 3 to "Tarde", 0 to "No enviar").forEach { (t, nombre) ->
            val elegido = r.turno == t
            Row(
                Modifier.weight(1f).height(54.dp).clip(RoundedCornerShape(12.dp))
                    .background(if (elegido) (if (t == 0) C.Gris else C.Verde) else Color.White)
                    .border(1.dp, if (elegido) Color.Transparent else C.Linea, RoundedCornerShape(12.dp))
                    .clickable { r.turno = t },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
            ) {
                if (t != 0) {
                    Icon(if (t == 1) Iconos.Sol else Iconos.Luna, null, tint = if (elegido) Color.White else C.Gris, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                }
                Text(nombre, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = if (elegido) Color.White else C.Texto, maxLines = 1)
            }
        }
    }
}

// ---------- Confirmación ----------
@Composable
fun Confirmacion(l: Logica, cerrar: () -> Unit) {
    val alertas = l.alertas()
    var aceptaAlertas by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = cerrar,
        shape = RoundedCornerShape(24.dp),
        title = { Text("¿Enviar a SIIADA?", fontSize = 26.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                l.resumen().forEach { linea ->
                    Row {
                        Icon(Icons.Filled.Check, null, tint = C.Verde, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(linea, fontSize = 16.sp)
                    }
                }
                if (alertas.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Tarjeta(borde = C.Rojo, fondo = C.RojoSuave) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Warning, null, tint = C.Rojo)
                            Spacer(Modifier.width(8.dp))
                            Text("Números fuera de lo normal", fontWeight = FontWeight.Bold, color = C.Rojo, fontSize = 17.sp)
                        }
                        alertas.forEach { Text(it, fontSize = 15.sp) }
                        Row(
                            Modifier.fillMaxWidth().clickable { aceptaAlertas = !aceptaAlertas },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(aceptaAlertas, { aceptaAlertas = it })
                            Text("Revisé la hoja y estos números son correctos", fontSize = 16.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        },
        confirmButton = {
            BotonGrande("Sí, enviar", enabled = alertas.isEmpty() || aceptaAlertas) { cerrar(); l.enviar() }
        },
        dismissButton = { BotonSecundario("Corregir") { cerrar() } },
    )
}

// ---------- Resultado ----------
@Composable
fun Listo(l: Logica, abrirCamara: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically),
    ) {
        var visible by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { visible = true }
        val escala by androidx.compose.animation.core.animateFloatAsState(
            if (visible) 1f else 0.3f, androidx.compose.animation.core.spring(dampingRatio = 0.45f, stiffness = 300f), label = "check",
        )
        Box(Modifier.size(130.dp).graphicsLayer { scaleX = escala; scaleY = escala }.clip(CircleShape)
            .background(if (l.envioPendiente) C.Ambar else C.Verde), contentAlignment = Alignment.Center) {
            Icon(if (l.envioPendiente) Iconos.Historico else Icons.Filled.Check, "Listo", tint = Color.White, modifier = Modifier.size(72.dp))
        }
        if (l.envioPendiente) {
            Text("Guardado en la tablet", fontSize = 30.sp, fontWeight = FontWeight.Black, color = C.Naranja)
            Aviso("No hubo conexión con SIIADA. Lo revisado NO se perdió: quedó guardado y RAAT lo enviará solo cuando vuelva la conexión, aunque cierres la app. Puedes seguir con la siguiente hoja.", C.Ambar, C.AmbarSuave)
        } else {
            Text("¡Guardado en SIIADA!", fontSize = 32.sp, fontWeight = FontWeight.Black, color = C.Verde)
        }
        Tarjeta(Modifier.widthIn(max = 640.dp)) {
            l.bitacora.forEach { Text(it, fontSize = 17.sp) }
        }
        if (l.haySiguiente()) {
            BotonGrande("Siguiente hoja (${l.indiceTanda + 2} de ${l.tanda.size})", Modifier.widthIn(min = 320.dp), icono = Iconos.Enviar) { l.siguienteHoja() }
            TextButton(onClick = { l.nuevaHoja() }) { Text("Terminar y volver al inicio", fontSize = 16.sp) }
        } else {
            BotonGrande("Volver al inicio", Modifier.widthIn(min = 320.dp)) { l.nuevaHoja() }
        }
    }
}

@Composable
fun ErrorPantalla(l: Logica) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        Box(Modifier.size(110.dp).clip(CircleShape).background(C.RojoSuave), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Warning, null, tint = C.Rojo, modifier = Modifier.size(60.dp))
        }
        Text("Algo no salió bien", fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text(l.mensaje, fontSize = 17.sp, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 640.dp))
        l.bitacora.forEach { Text(it, fontSize = 16.sp) }
        Column(Modifier.widthIn(max = 480.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (l.secciones.isNotEmpty()) BotonSecundario("Volver a la revisión", Modifier.fillMaxWidth()) { l.pantalla = Pantalla.REVISION }
            BotonGrande("Empezar de nuevo", Modifier.fillMaxWidth()) { l.nuevaHoja() }
        }
        TextButton(onClick = { l.pantalla = Pantalla.CONFIG }) {
            Icon(Icons.Filled.Settings, null); Spacer(Modifier.width(6.dp)); Text("Configuración", fontSize = 16.sp)
        }
    }
}
