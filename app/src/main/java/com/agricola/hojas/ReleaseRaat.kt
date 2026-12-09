package com.agricola.hojas

import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

internal data class ReleaseRaat(val version: String, val activo: Long, val bytes: Long, val sha256: String?)

internal object ReleasesGitHub {
    private const val API = "https://api.github.com/repos/Grawkles/RAAT-ADA/releases"
    private val etiqueta = Regex("""[vV]?(\d+\.\d+\.\d+)""")

    fun interpretar(json: JSONObject, instalada: String): ReleaseRaat? {
        if (json.getBoolean("draft") || json.getBoolean("prerelease")) return null
        val version = etiqueta.matchEntire(json.getString("tag_name"))?.groupValues?.get(1)
            ?: throw IOException("El tag del release debe tener el formato v1.9.2.")
        val actual = instalada.split('.').map { it.toInt() }
        val orden = version.split('.').map { it.toInt() }.zip(actual)
            .firstOrNull { (nueva, anterior) -> nueva != anterior }
        if (orden == null || orden.first < orden.second) return null
        val assets = json.getJSONArray("assets")
        val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
            .filter { it.optString("name").endsWith(".apk", true) && it.optString("state") == "uploaded" }
            .singleOrNull() ?: throw IOException("El release debe tener un único APK universal adjunto.")
        val bytes = apk.getLong("size")
        require(bytes > 0) { "El APK publicado está vacío." }
        val hash = if (apk.isNull("digest")) null else apk.getString("digest").let {
            require(it.matches(Regex("sha256:[0-9a-fA-F]{64}"))) { "GitHub devolvió una huella de archivo inválida." }
            it.substringAfter(':').lowercase()
        }
        return ReleaseRaat(version, apk.getLong("id"), bytes, hash)
    }

    fun consultar(instalada: String, token: String): ReleaseRaat? =
        respuesta("$API/latest", token, "application/vnd.github+json") { conexion ->
            interpretar(JSONObject(conexion.inputStream.bufferedReader().use { it.readText() }), instalada)
        }

    fun descargar(release: ReleaseRaat, destino: File, token: String, progreso: (Int) -> Unit) {
        respuesta("$API/assets/${release.activo}", token, "application/octet-stream") { conexion ->
            val digest = MessageDigest.getInstance("SHA-256")
            var total = 0L
            var anterior = -1
            conexion.inputStream.use { entrada ->
                destino.outputStream().buffered().use { salida ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val leidos = entrada.read(buffer)
                        if (leidos == -1) break
                        total += leidos
                        check(total <= release.bytes) { "El APK supera el tamaño publicado." }
                        salida.write(buffer, 0, leidos)
                        digest.update(buffer, 0, leidos)
                        val porcentaje = (total * 100 / release.bytes).toInt()
                        if (porcentaje != anterior) { progreso(porcentaje); anterior = porcentaje }
                    }
                }
            }
            check(total == release.bytes) { "La descarga quedó incompleta. Intenta de nuevo." }
            if (release.sha256 != null) {
                val hash = digest.digest().joinToString("") { "%02x".format(it) }
                check(hash == release.sha256) { "El APK descargado no coincide con el publicado." }
            }
        }
    }

    private fun <T> respuesta(origen: String, token: String, aceptar: String, leer: (HttpURLConnection) -> T): T {
        var url = URL(origen)
        repeat(6) {
            val conexion = url.openConnection() as HttpURLConnection
            try {
                conexion.instanceFollowRedirects = false
                conexion.connectTimeout = 12_000
                conexion.readTimeout = 30_000
                conexion.setRequestProperty("User-Agent", "RAAT-Android")
                conexion.setRequestProperty("Accept", aceptar)
                if (url.host == "api.github.com" && url.port in listOf(-1, 443) && token.isNotBlank()) {
                    conexion.setRequestProperty("Authorization", "Bearer $token")
                }
                when (val codigo = conexion.responseCode) {
                    200 -> return leer(conexion)
                    301, 302, 303, 307, 308 -> {
                        val destino = conexion.getHeaderField("Location") ?: throw IOException("Redirección sin destino.")
                        url = URL(url, destino)
                        require(url.protocol == "https" && url.userInfo == null) { "Redirección de descarga inválida." }
                    }
                    401, 403, 429 -> throw IOException("GitHub denegó el acceso o alcanzó su límite de consultas. Revisa el acceso en Configuración o intenta más tarde.")
                    404 -> throw IOException("GitHub no encontró el release. Verifica que esté publicado y configura el acceso si el repositorio es privado.")
                    else -> throw IOException("GitHub respondió con el código $codigo.")
                }
            } finally {
                conexion.disconnect()
            }
        }
        throw IOException("GitHub devolvió demasiadas redirecciones.")
    }
}
