import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use(::load)
}
fun credential(name: String): String =
    (providers.gradleProperty(name).orNull ?: System.getenv(name) ?: localProperties.getProperty(name, "")).trim()

val apiId = credential("TG_API_ID")
val apiHash = credential("TG_API_HASH")
val folderInviteLink = credential("TG_FOLDER_INVITE_LINK")

// Optional small APK for a physical TV; omit to keep the universal build.
val targetAbi = providers.gradleProperty("targetAbi").orNull?.trim()?.also {
    require(it in setOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64")) {
        "Unsupported targetAbi: " + it
    }
}

android {
    namespace = "ru.kiiy.telegramtv"
    compileSdk = 35

    defaultConfig {
        applicationId = "ru.kiiy.telegramtv"
        targetAbi?.let { selectedAbi -> ndk { abiFilters += selectedAbi } }
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("int", "TG_API_ID", apiId.ifBlank { "0" })
        buildConfigField("String", "TG_API_HASH", "\"$apiHash\"")
        buildConfigField("String", "TG_FOLDER_INVITE_LINK", "\"$folderInviteLink\"")
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    debugImplementation("androidx.compose.ui:ui-tooling")
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")
    implementation("androidx.media3:media3-datasource:1.5.1")
    implementation("io.github.tdlib-android:core:0.1.1")
    implementation("com.google.zxing:core:3.5.3")
    testImplementation("junit:junit:4.13.2")
}
