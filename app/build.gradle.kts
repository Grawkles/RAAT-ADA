// Clave de Gemini de PRODUCCIÓN (C:\atools\gemini.txt). Las pruebas usan otra (gemini_pruebas.txt).
val geminiKey: String = file("C:/atools/gemini.txt").let { if (it.exists()) it.readText().trim() else "" }
val geminiModelo: String = file("C:/atools/gemini_modelo.txt").let { if (it.exists()) it.readText().trim() else "gemini-2.5-flash" }

// Firma propia y FIJA de RAAT (C:\atools, fuera del repo). Con la misma clave
// en cada compilación, Android permite actualizar la app sin desinstalarla.
// Si el keystore no está en este PC, se usa la firma debug normal (no rompe la build).
val raatKeystore = file("C:/atools/raat-release.jks")
val raatPassFile = file("C:/atools/raat-keystore-pass.txt")
val raatPass: String? = if (raatKeystore.exists() && raatPassFile.exists()) raatPassFile.readText().trim() else null

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.agricola.hojas"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.agricola.hojas"
        minSdk = 26
        targetSdk = 35
        versionCode = 29
        versionName = "1.9.2"
        buildConfigField("String", "GEMINI_KEY", "\"${geminiKey.replace("\"", "")}\"")
        buildConfigField("String", "GEMINI_MODELO", "\"${geminiModelo.replace("\"", "")}\"")
    }
    signingConfigs {
        if (raatPass != null) {
            create("raat") {
                storeFile = raatKeystore
                storePassword = raatPass
                keyAlias = "raat"
                keyPassword = raatPass
            }
        }
    }
    buildTypes {
        // La misma firma fija para debug y release: así cualquier APK actualiza
        // sobre otro sin "No se instaló la app". Fallback a firma debug si no hay keystore.
        val raatSigning = signingConfigs.findByName("raat")
        release {
            isMinifyEnabled = false
            if (raatSigning != null) signingConfig = raatSigning
        }
        debug {
            if (raatSigning != null) signingConfig = raatSigning
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
}

dependencies {
    val bom = platform("androidx.compose:compose-bom:2024.09.02")
    implementation(bom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
