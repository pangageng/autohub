plugins { id("com.android.application") version "8.7.3" }

android {
    namespace = "id.autohub.ujihost"
    compileSdk = 35
    defaultConfig {
        applicationId = "id.autohub.ujihost"
        minSdk = 30
        targetSdk = 34
        versionCode = 1
        versionName = "1"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("androidx.car.app:app:1.4.0")
    implementation("androidx.car.app:app-projected:1.4.0")
}
