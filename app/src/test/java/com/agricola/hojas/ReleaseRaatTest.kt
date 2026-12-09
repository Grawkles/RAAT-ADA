package com.agricola.hojas

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class ReleaseRaatTest {
    private fun apk() = JSONObject().put("name", "RAAT.apk").put("state", "uploaded")
        .put("id", 42L).put("size", 1024L)

    private fun release(tag: String) = JSONObject().put("tag_name", tag)
        .put("draft", false).put("prerelease", false).put("assets", JSONArray().put(apk()))

    @Test fun comparaVersionesNumericamente() {
        assertEquals("1.10.0", ReleasesGitHub.interpretar(release("v1.10.0"), "1.9.2")?.version)
        assertNull(ReleasesGitHub.interpretar(release("1.9.2"), "1.9.2"))
        assertNull(ReleasesGitHub.interpretar(release("v1.9.1"), "1.9.2"))
    }

    @Test fun ignoraVersionesDePruebaYBorradores() {
        for (campo in listOf("draft", "prerelease")) {
            assertNull(ReleasesGitHub.interpretar(release("v2.0.0-beta").put(campo, true), "1.9.2"))
        }
    }

    @Test fun requiereUnSoloApkPublicado() {
        val release = release("v1.9.3")
        release.getJSONArray("assets").put(apk().put("name", "notas.txt"))
        assertEquals(42L, ReleasesGitHub.interpretar(release, "1.9.2")!!.activo)
        release.getJSONArray("assets").put(apk())
        assertThrows(IOException::class.java) { ReleasesGitHub.interpretar(release, "1.9.2") }
        release.put("assets", JSONArray().put(apk().put("state", "starter")))
        assertThrows(IOException::class.java) { ReleasesGitHub.interpretar(release, "1.9.2") }
    }

    @Test fun compruebaMetadatosDelArchivo() {
        val release = release("v2.0.0")
        val asset = release.getJSONArray("assets").getJSONObject(0)
        asset.put("digest", "sha256:" + "ab".repeat(32))
        assertEquals("ab".repeat(32), ReleasesGitHub.interpretar(release, "1.9.2")!!.sha256)
        asset.put("digest", "sha256:123")
        assertThrows(IllegalArgumentException::class.java) { ReleasesGitHub.interpretar(release, "1.9.2") }
        asset.remove("digest")
        asset.put("size", 0)
        assertThrows(IllegalArgumentException::class.java) { ReleasesGitHub.interpretar(release, "1.9.2") }
    }
}
