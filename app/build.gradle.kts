// Clave de Groq incluida en el APK (pedido del usuario). Se lee de C:\atools\groq.txt al compilar.
val groqKey: String = file("C:/atools/groq.txt").let { if (it.exists()) it.readText().trim() else "" }
// Clave de Gemini de PRODUCCIÓN (C:\atools\gemini.txt). Las pruebas usan otra (gemini_pruebas.txt).
val geminiKey: String = file("C:/atools/gemini.txt").let { if (it.exists()) it.readText().trim() else "" }
val geminiModelo: String = file("C:/atools/gemini_modelo.txt").let { if (it.exists()) it.readText().trim() else "gemini-2.5-flash" }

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
        versionCode = 28
        versionName = "1.9.1"
        buildConfigField("String", "GROQ_KEY", "\"${groqKey.replace("\"", "")}\"")
        buildConfigField("String", "GEMINI_KEY", "\"${geminiKey.replace("\"", "")}\"")
        buildConfigField("String", "GEMINI_MODELO", "\"${geminiModelo.replace("\"", "")}\"")
    }
    buildTypes {
        release { isMinifyEnabled = false }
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
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    testImplementation("junit:junit:4.13.2")
}
