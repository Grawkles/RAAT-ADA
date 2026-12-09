package com.agricola.hojas

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * Iconos propios de RAAT (vectoriales, 24x24). Algunos trazos siguen el
 * estilo de Material Icons (licencia Apache 2.0).
 */
object Iconos {
    private fun icono(nombre: String, rellenos: List<String> = emptyList(), trazos: List<String> = emptyList()): ImageVector {
        val b = ImageVector.Builder(nombre, 24.dp, 24.dp, 24f, 24f)
        rellenos.forEach { b.addPath(addPathNodes(it), fill = SolidColor(Color.Black)) }
        trazos.forEach {
            b.addPath(
                addPathNodes(it), stroke = SolidColor(Color.Black), strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
            )
        }
        return b.build()
    }

    val Camara = icono(
        "camara",
        rellenos = listOf(
            "M12,8.8a3.2,3.2 0,1 0,0 6.4a3.2,3.2 0,1 0,0 -6.4z",
            "M9,2L7.17,4H4C2.9,4 2,4.9 2,6v12c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2V6c0,-1.1 -0.9,-2 -2,-2h-3.17L15,2H9zM12,17c-2.76,0 -5,-2.24 -5,-5s2.24,-5 5,-5 5,2.24 5,5 -2.24,5 -5,5z",
        ),
    )

    val Sol = icono(
        "sol",
        rellenos = listOf("M12,7.5a4.5,4.5 0,1 0,0 9a4.5,4.5 0,1 0,0 -9z"),
        trazos = listOf("M12,1.5v2.5M12,20v2.5M1.5,12h2.5M20,12h2.5M4.6,4.6l1.8,1.8M17.6,17.6l1.8,1.8M4.6,19.4l1.8,-1.8M17.6,6.4l1.8,-1.8"),
    )

    val Luna = icono(
        "luna",
        rellenos = listOf("M12.6,2.5a9.5,9.5 0,1 0,8.9 12.9a7.6,7.6 0,1 1,-8.9 -12.9z"),
    )

    val Termometro = icono(
        "termometro",
        rellenos = listOf(
            "M15,13V5c0,-1.66 -1.34,-3 -3,-3S9,3.34 9,5v8c-1.21,0.91 -2,2.37 -2,4c0,2.76 2.24,5 5,5s5,-2.24 5,-5c0,-1.63 -0.79,-3.09 -2,-4zM11,5c0,-0.55 0.45,-1 1,-1s1,0.45 1,1v6h-2V5z",
        ),
    )

    val Escoba = icono(
        "escoba",
        rellenos = listOf(
            "M16,11h-1V3c0,-1.1 -0.9,-2 -2,-2h-2C9.9,1 9,1.9 9,3v8H8c-2.76,0 -5,2.24 -5,5v7h18v-7C21,13.24 18.76,11 16,11zM19,21h-2v-3c0,-0.55 -0.45,-1 -1,-1s-1,0.45 -1,1v3h-2v-3c0,-0.55 -0.45,-1 -1,-1s-1,0.45 -1,1v3H9v-3c0,-0.55 -0.45,-1 -1,-1s-1,0.45 -1,1v3H5v-5c0,-1.65 1.35,-3 3,-3h8c1.65,0 3,1.35 3,3V21z",
        ),
    )

    val Enviar = icono("enviar", rellenos = listOf("M2.01,21L23,12 2.01,3 2,10l15,2 -15,2z"))

    val Nota = icono(
        "nota",
        rellenos = listOf("M14,2H6C4.9,2 4,2.9 4,4v16c0,1.1 0.9,2 2,2h12c1.1,0 2,-0.9 2,-2V8l-6,-6zM16,18H8v-2h8v2zM16,14H8v-2h8v2zM13,9V3.5L18.5,9H13z"),
    )

    val Historico = icono(
        "historico",
        rellenos = listOf("M11.99,2C6.47,2 2,6.48 2,12s4.47,10 9.99,10C17.52,22 22,17.52 22,12S17.52,2 11.99,2zM12,20c-4.42,0 -8,-3.58 -8,-8s3.58,-8 8,-8 8,3.58 8,8 -3.58,8 -8,8zM12.5,7H11v6l5.25,3.15 0.75,-1.23 -4.5,-2.67z"),
    )

    val Sala = icono(
        "sala",
        rellenos = listOf("M12,3L2,12h3v8h6v-6h2v6h6v-8h3L12,3z"),
    )
}
