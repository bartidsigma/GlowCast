plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "com.bartidsigma.glowcast"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.bartidsigma.glowcast"
        minSdk = 26; targetSdk = 36; versionCode = 2; versionName = "1.1"
    }
    // Stały klucz debug: bez tego każdy build w CI miałby inny podpis
    // i Android odmówiłby aktualizacji zainstalowanej aplikacji.
    signingConfigs.getByName("debug") {
        storeFile = rootProject.file("debug.p12"); storeType = "pkcs12"
        storePassword = "android"; keyAlias = "androiddebugkey"; keyPassword = "android"
    }
    buildFeatures { compose = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.04.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.datastore:datastore-preferences:1.1.4")
    implementation("org.nanohttpd:nanohttpd:2.3.1")
}
