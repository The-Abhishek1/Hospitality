import java.util.Properties
import java.util.Base64

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

val local = Properties().apply {
    rootProject.file(providers.gradleProperty("hospitality.configFile").orNull ?: "local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

val publicKey = local.getProperty("supabase.anonKey", "")
require(!publicKey.startsWith("sb_secret_") && (publicKey.isBlank() || publicKey.startsWith("sb_publishable_") || runCatching {
    String(Base64.getUrlDecoder().decode(publicKey.split(".")[1])).contains(Regex("\"role\"\\s*:\\s*\"anon\""))
}.getOrDefault(false))) { "Only a Supabase publishable or anon key may be compiled into Android." }

android {
    namespace = "com.hospitality.staff"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.hospitality.staff"
        minSdk = 26
        targetSdk = 35
        versionCode = 4
        versionName = "0.4.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "SUPABASE_URL", "\"${local.getProperty("supabase.url", "http://10.0.2.2:54321")}\"")
        buildConfigField("String", "APP_URL", "\"${local.getProperty("app.url", "https://xcloak-hospitality.vercel.app")}\"")
        buildConfigField("String", "SUPABASE_ANON_KEY", "\"${local.getProperty("supabase.anonKey", "")}\"")
    }
    buildTypes {
        debug { manifestPlaceholders["cleartext"] = "true" }   // local Supabase over http
        release { manifestPlaceholders["cleartext"] = "false"; isMinifyEnabled = true; proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro") }
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation(platform("androidx.compose:compose-bom:2024.10.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")

    implementation(platform("io.github.jan-tennert.supabase:bom:3.0.3"))
    implementation("io.github.jan-tennert.supabase:auth-kt")
    implementation("io.github.jan-tennert.supabase:postgrest-kt")
    implementation("io.ktor:ktor-client-android:3.0.3")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
}
