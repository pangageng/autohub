// Aplikasi uji terpisah "Ruang Virtual": memeriksa di HP asli apakah HyperOS mengizinkan ruang terpisah + layar virtual.
// AutoHub sendiri tidak berubah. Kode pairing dipakai bersama dari modul app.
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "id.autohub.app"
    compileSdk = 35
    defaultConfig {
        applicationId = "id.autohub.ruang"
        minSdk = 31
        targetSdk = 34
        versionCode = (System.getenv("VERSION_CODE") ?: "1").toInt()
        versionName = "uji-" + (System.getenv("VERSION_CODE") ?: "0")
    }
    signingConfigs {
        create("uji") {
            storeFile = rootProject.file("signing/autohub-debug.jks")
            storePassword = "android"
            keyAlias = "autohub"
            keyPassword = "android"
        }
    }
    buildTypes { release { isMinifyEnabled = false; signingConfig = signingConfigs.getByName("uji") } }
    sourceSets["main"].java.srcDir("../app/src/main/java/id/autohub/app/adb")
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    lint { checkReleaseBuilds = false }
    packaging {
        jniLibs.useLegacyPackaging = true
        resources.excludes += setOf("META-INF/versions/9/OSGI-INF/MANIFEST.MF", "META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*")
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("com.github.MuntashirAkon:libadb-android:3.1.1")
    implementation("com.github.MuntashirAkon:sun-security-android:1.1")
    implementation("org.conscrypt:conscrypt-android:2.5.3")
}
