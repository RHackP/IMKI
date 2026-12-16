plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Nomor build naik otomatis tiap build di GitHub (gak ada nama versi yang ditampilkan).
val buildNumber = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()

// Key bawaan dari GitHub Secret (IMKI_GEMINI_KEY / IMKI_GROQ_KEY). Disamarkan, bukan dienkripsi.
fun hidden(name: String): String {
    val v = System.getenv(name)?.trim().orEmpty()
    if (v.isEmpty()) return ""
    return v.reversed().toByteArray().joinToString("") { "%02x".format(it) }
}

android {
    namespace = "id.imki.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "id.imki.app"
        minSdk = 26
        targetSdk = 35
        versionCode = buildNumber
        versionName = "IMKI"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
        buildConfigField("String", "BUILTIN_GEMINI", "\"${hidden("IMKI_GEMINI_KEY")}\"")
        buildConfigField("String", "BUILTIN_GROQ", "\"${hidden("IMKI_GROQ_KEY")}\"")
    }

    signingConfigs {
        // Kunci tetap supaya APK baru bisa langsung di-install menimpa yang lama.
        create("imki") {
            storeFile = file("imki.keystore")
            storePassword = "jarvis123"
            keyAlias = "jarvis"
            keyPassword = "jarvis123"
        }
    }

    buildTypes {
        getByName("debug") { signingConfig = signingConfigs.getByName("imki") }
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("imki")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources.excludes += setOf("META-INF/AL2.0", "META-INF/LGPL2.1")
        jniLibs.useLegacyPackaging = true
    }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    val bom = platform("androidx.compose:compose-bom:2025.12.01")
    implementation(bom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.activity:activity-compose:1.12.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-service:2.9.4")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("androidx.exifinterface:exifinterface:1.3.7")

    // Kamera + scan barcode (offline, model di dalam APK)
    implementation("androidx.camera:camera-camera2:1.5.2")
    implementation("androidx.camera:camera-lifecycle:1.5.2")
    implementation("androidx.camera:camera-view:1.5.2")
    implementation("com.google.mlkit:barcode-scanning:17.3.0")
    implementation("com.google.android.gms:play-services-mlkit-subject-segmentation:16.0.0-beta1")
    implementation("org.osmdroid:osmdroid-android:6.1.20")
    implementation("androidx.media3:media3-transformer:1.11.1")
    implementation("androidx.media3:media3-effect:1.11.1")
    implementation("androidx.media3:media3-common:1.11.1")
    implementation("androidx.media3:media3-exoplayer:1.11.1")
    implementation("androidx.media3:media3-ui:1.11.1")
    // Bikin barcode/QR
    implementation("com.google.zxing:core:3.5.4")

    // AI offline di HP
    implementation("com.google.mediapipe:tasks-genai:0.10.27")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")

    // "IMKI please ON/OFF" offline
    implementation("com.alphacephei:vosk-android:0.3.75")
    implementation("net.java.dev.jna:jna:5.18.1@aar")
}
