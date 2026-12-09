package com.agricola.hojas

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.withResumed

@Composable
internal fun AjustesActualizacion(a: Actualizador) {
    var editarAcceso by remember { mutableStateOf(false) }
    val disponible = !a.consultando && !a.descargando
    Text("Actualizaciones · RAAT ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleMedium)
    TextButton(enabled = disponible, onClick = { a.consultar(manual = true) }) {
        Text(if (a.consultando) "Buscando…" else "Buscar actualización")
    }
    if (a.mensaje.isNotBlank()) Text(a.mensaje)
    TextButton(enabled = disponible, onClick = { editarAcceso = true }) { Text("Acceso a GitHub") }
    if (editarAcceso) {
        var token by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { editarAcceso = false },
            title = { Text("Acceso a GitHub") },
            text = { Column {
                Text("Para un repositorio privado, usa un token con permiso de lectura de contenido para RAAT-ADA. Guarda el campo vacío para usar acceso público.")
                OutlinedTextField(value = token, onValueChange = { token = it }, singleLine = true,
                    label = { Text("Token de solo lectura") }, visualTransformation = PasswordVisualTransformation())
            } },
            confirmButton = { TextButton(enabled = disponible, onClick = {
                editarAcceso = false
                a.consultar(manual = true, nuevoToken = token)
            }) { Text("Guardar y comprobar") } },
            dismissButton = { TextButton(onClick = { editarAcceso = false }) { Text("Cancelar") } },
        )
    }
}

@Composable
internal fun AvisoActualizacion(a: Actualizador, lifecycle: Lifecycle) {
    val release = a.release ?: return
    if (!a.aviso) return
    val ctx = LocalContext.current
    fun instalar() {
        val apk = a.apk ?: return
        try {
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fotos", apk)
            ctx.startActivity(Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } catch (_: RuntimeException) { a.falloInstalador("Android no pudo abrir el instalador de paquetes.") }
    }
    val permiso = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (ctx.packageManager.canRequestPackageInstalls()) instalar()
        else a.falloInstalador("Autoriza a RAAT a instalar actualizaciones para continuar.")
    }
    LaunchedEffect(a.abrirInstalador) {
        if (a.abrirInstalador) lifecycle.withResumed {
            a.consumirApertura()
            if (ctx.packageManager.canRequestPackageInstalls()) instalar()
            else try {
                permiso.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}")))
            } catch (_: RuntimeException) { a.falloInstalador("Abre los ajustes de Android y permite instalar apps desde RAAT.") }
        }
    }
    AlertDialog(
        onDismissRequest = { if (!a.descargando) a.posponer() },
        title = { Text("RAAT ${release.version} disponible") },
        text = { Column {
            if (a.descargando) {
                Text("Descargando… ${a.porcentaje} %")
                LinearProgressIndicator(progress = { a.porcentaje / 100f })
            } else if (a.mensaje.isNotBlank() && a.mensaje != "Versión ${release.version} disponible.") {
                Text(a.mensaje)
            } else {
                Text("Tienes RAAT ${BuildConfig.VERSION_NAME}. Android te pedirá confirmar la actualización.")
            }
        } },
        confirmButton = { TextButton(enabled = !a.descargando && !a.consultando, onClick = { a.actualizar() }) {
            Text(if (a.apk == null) "Actualizar" else "Instalar actualización")
        } },
        dismissButton = { TextButton(enabled = !a.descargando, onClick = { a.posponer() }) { Text("Más tarde") } },
    )
}
