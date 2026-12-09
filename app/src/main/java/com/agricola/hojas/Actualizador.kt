package com.agricola.hojas

import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private class AccesoGitHub(app: Application) {
    private val archivo = AtomicFile(File(app.noBackupFilesDir, "github.enc"))
    private val alias = "raat.github.releases"

    private fun clave(): SecretKey {
        val almacen = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (almacen.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
    }

    fun leer(): String {
        val datos = try { archivo.readFully() } catch (_: java.io.FileNotFoundException) { return "" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, clave(), GCMParameterSpec(128, datos, 0, 12))
        return cipher.doFinal(datos, 12, datos.size - 12).toString(Charsets.UTF_8)
    }

    fun guardar(token: String) {
        if (token.isEmpty()) { archivo.delete(); return }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, clave())
        val datos = cipher.iv + cipher.doFinal(token.toByteArray(Charsets.UTF_8))
        val salida = archivo.startWrite()
        try {
            salida.write(datos)
            archivo.finishWrite(salida)
        } catch (e: Exception) {
            archivo.failWrite(salida)
            throw e
        }
    }
}

class Actualizador(private val app: Application) : AndroidViewModel(app) {
    private val acceso = AccesoGitHub(app)
    private val directorio = File(app.cacheDir, "actualizaciones")
    private var ultimaConsulta: Long? = null
    internal var release by mutableStateOf<ReleaseRaat?>(null)
        private set
    var consultando by mutableStateOf(false)
        private set
    var descargando by mutableStateOf(false)
        private set
    var porcentaje by mutableStateOf(0)
        private set
    var aviso by mutableStateOf(false)
        private set
    var mensaje by mutableStateOf("")
        private set
    var apk by mutableStateOf<File?>(null)
        private set
    var abrirInstalador by mutableStateOf(false)
        private set

    fun consultar(manual: Boolean = false, nuevoToken: String? = null) {
        if (consultando || descargando || abrirInstalador) return
        val ahora = SystemClock.elapsedRealtime()
        if (!manual && ultimaConsulta?.let { ahora - it < 60 * 60_000L } == true) return
        ultimaConsulta = ahora
        consultando = true
        viewModelScope.launch {
            try {
                val nueva = withContext(Dispatchers.IO) {
                    nuevoToken?.let { acceso.guardar(it.trim()) }
                    ReleasesGitHub.consultar(BuildConfig.VERSION_NAME, acceso.leer())
                }
                if (nueva != release) { apk = null; aviso = nueva != null }
                if (manual && nueva != null) aviso = true
                release = nueva
                mensaje = if (nueva == null) "RAAT está al día." else "Versión ${nueva.version} disponible."
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { mensaje = e.localizedMessage ?: "No se pudo consultar GitHub." }
            finally { consultando = false }
        }
    }

    fun posponer() { aviso = false }

    fun actualizar() {
        if (descargando || consultando) return
        val nueva = release ?: return
        val listo = apk
        if (listo != null && listo.isFile) { abrirInstalador = true; return }
        apk = null
        porcentaje = 0
        descargando = true
        mensaje = ""
        viewModelScope.launch {
            try {
                apk = withContext(Dispatchers.IO) {
                    directorio.mkdirs()
                    val temporal = File.createTempFile("raat-", ".part", directorio)
                    try {
                        ReleasesGitHub.descargar(nueva, temporal, acceso.leer()) { porcentaje = it }
                        val final = File(directorio, "RAAT.apk")
                        // PackageManager espera un archivo con extensión .apk.
                        check(temporal.renameTo(final)) { "No se pudo guardar el APK." }
                        try { validarPaquete(final, nueva.version) } catch (e: Exception) { final.delete(); throw e }
                        final
                    } finally { temporal.delete() }
                }
                abrirInstalador = true
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { mensaje = e.localizedMessage ?: "No se pudo descargar la actualización." }
            finally { descargando = false }
        }
    }

    fun consumirApertura() { abrirInstalador = false }
    fun falloInstalador(texto: String) { mensaje = texto }

    @Suppress("DEPRECATION")
    private fun validarPaquete(archivo: File, version: String) {
        val pm = app.packageManager
        val nueva = pm.getPackageArchiveInfo(archivo.path, PackageManager.GET_SIGNATURES)
        val instalada = pm.getPackageInfo(app.packageName, PackageManager.GET_SIGNATURES)
        check(nueva != null && nueva.packageName == app.packageName && nueva.versionName == version) {
            "El APK no corresponde a RAAT o su versión no coincide con el tag."
        }
        val superior = if (Build.VERSION.SDK_INT >= 28) nueva.longVersionCode > instalada.longVersionCode
            else nueva.versionCode > instalada.versionCode
        check(superior) { "El versionCode del APK debe superar al de esta tablet." }
        val firmas = instalada.signatures.orEmpty().toSet()
        check(firmas.isNotEmpty() && firmas == nueva.signatures.orEmpty().toSet()) {
            "El APK tiene una firma distinta. Publica una compilación firmada con la clave de esta instalación."
        }
    }
}
