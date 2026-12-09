# RAAT · Registro Administrativo Automático de Temperaturas

App Android (Kotlin + Jetpack Compose) para la Galaxy Tab A11 que pasa a SIIADA las hojas
manuscritas "Manejo de Salas" (temperaturas, riegos y observaciones).

Flujo: RAAT copia el prompt maestro → ChatGPT lee las fotos de las hojas y responde en JSON →
RAAT compara con SIIADA y muestra solo lo que falta → el operario revisa → RAAT envía a SIIADA
(si no hay conexión queda en cola y se envía solo cuando vuelve la red).

## Regla del proyecto
**No se modifica SIIADA ni el servidor ADA.** La app solo usa las mismas direcciones que la
pantalla "Hoy" del módulo Tablet (`login.php`, `salas_activas.php`, `vista_hoy.php`,
`idr_hoy.php`, `tem_guardo.php`, `riegos/guardar.php`, `guardf.php`).

## Código
`app/src/main/java/com/agricola/hojas/`
- `MainActivity.kt`: pantallas (Compose)
- `Logica.kt`: flujo, revisión, tandas, borrador
- `ChatGpt.kt`: prompt maestro y lectura del JSON pegado
- `Siiada.kt`: cliente HTTP de SIIADA
- `Envios.kt`: cola de envíos y WorkManager
- `Memoria.kt`: datos locales (correcciones, histórico)
- `Modelo.kt`, `Iconos.kt`, `Gemini.kt` (lectura con IA dentro de la app, ya no se usa en el flujo principal)

## Compilar en otro PC
1. JDK 17 y Android SDK 35 (o Android Studio). Gradle 8.9 (`gradlew` incluido).
2. Crear `local.properties` con `sdk.dir=C:/ruta/al/sdk`.
3. Opcional (lectura con IA dentro de la app): clave en `C:\atools\gemini.txt`. El flujo con ChatGPT solo requiere configurar el acceso a SIIADA.
   Las claves nunca van en el repositorio.
4. `gradlew assembleDebug` → `app/build/outputs/apk/debug/app-debug.apk`.

En Windows, si la ruta tiene espacios y Gradle falla con "Unable to establish loopback connection",
usar `TMP`/`TEMP` sin espacios y `JAVA_TOOL_OPTIONS=-Djdk.net.unixdomain.tmpdir=C:\atools\tmp`.

`prueba/` tiene scripts usados para probar la lectura con IA (las fotos no se suben).

## Actualizar la tablet desde GitHub

Instala una vez RAAT 1.9.2 (o superior) sobre la app existente, con la misma firma. A partir de ahí la tablet consulta el último release estable de `Grawkles/RAAT-ADA` al abrir la app y cada hora mientras esté en primer plano. En Configuración puedes buscarlo en cualquier momento. El aviso aparece en Inicio, Configuración o al terminar una hoja.

1. Para publicar, aumenta `versionCode` y `versionName` en `app/build.gradle.kts`. Usa tres números, por ejemplo `1.9.3`.
2. Compila un APK universal con el mismo identificador y la misma clave de firma de la instalación en uso. Si se instaló un APK debug, usa el keystore original para actualizar esas tablets.
3. En GitHub Releases publica un release estable, márcalo como el más reciente y adjunta el APK firmado. Usa un tag que coincida con `versionName`, por ejemplo `v1.9.3`, y un único adjunto con extensión `.apk`.
4. En la tablet, pulsa **Actualizar**. La primera vez Android puede pedirte activar **Permitir desde esta fuente** para RAAT. Vuelve a la app y confirma la instalación en el diálogo de Android.

Si el repositorio es privado, configura una vez **Configuración → Acceso a GitHub** con un token de acceso detallado limitado a este repositorio y al permiso **Contents: Read-only**. RAAT lo guarda cifrado en la tablet. Si caduca, reemplázalo en esa pantalla. Para releases públicos basta el acceso anónimo.
