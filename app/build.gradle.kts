plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "app.cleanmap"
    compileSdk = 35
    defaultConfig {
        applicationId = "app.cleanmap"
        minSdk = 30
        targetSdk = 35
        val build = System.getenv("BUILD_NUMBER")?.toIntOrNull() ?: 1
        versionCode = build
        versionName = "0.4.$build"
    }
    // A private key from repository secrets when present, otherwise the test key in the repo
    signingConfigs {
        create("release") {
            val own = System.getenv("KEYSTORE_FILE")
            storeFile = if (own != null) file(own) else file("debug.keystore")
            storePassword = if (own != null) System.getenv("KEYSTORE_PASSWORD") else "android"
            keyAlias = if (own != null) System.getenv("KEY_ALIAS") else "androiddebugkey"
            keyPassword = storePassword
        }
    }
    buildTypes { getByName("release") { signingConfig = signingConfigs.getByName("release") } }
    buildFeatures { compose = true; aidl = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
}
