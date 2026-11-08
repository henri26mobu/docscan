plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "org.docscan.app"
    compileSdk = 36
    defaultConfig {
        applicationId = "org.docscan.app"
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }
    buildFeatures { compose = true }
    // F-Droid: no dependency metadata blob
    dependenciesInfo { includeInApk = false; includeInBundle = false }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.navigation.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.camera.core)
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.view)
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.24.1") // pinned: the .ort model format depends on it
    implementation(libs.tesseract)
    testImplementation(libs.junit)
    testImplementation(libs.pdfbox) // validation only, never shipped (JVM unit tests)
    testImplementation(libs.json)
}
