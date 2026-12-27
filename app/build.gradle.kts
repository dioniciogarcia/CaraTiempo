plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
// Config is only client metadata; the Worker service account is never bundled.
if (file("google-services.json").exists()) apply(plugin = "com.google.gms.google-services")
android {
    namespace = "com.caratiempo.app"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.caratiempo.app"
        minSdk = 31
        targetSdk = 35
        versionCode = 22
        versionName = "0.9.0"
        // Phones only; leaves out 28 MB of code for desktop processors.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("com.google.firebase:firebase-messaging:24.1.2")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.10.0")
    // Firebase brings a legacy Fragment dependency; Activity Result requires a recent version.
    implementation("androidx.fragment:fragment:1.8.5")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("io.github.webrtc-sdk:android:137.7151.03")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
}

