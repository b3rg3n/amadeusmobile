plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp") version "2.3.9"
}

ksp {
    arg("room.schemaLocation", file("schemas").absolutePath)
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    val cameraX = "1.5.3"
    implementation("androidx.camera:camera-camera2:$cameraX")
    implementation("androidx.camera:camera-lifecycle:$cameraX")
    implementation("androidx.camera:camera-view:$cameraX")
    implementation("androidx.exifinterface:exifinterface:1.4.1")
    implementation("io.noties.markwon:core:4.6.2")
    implementation("io.noties.markwon:ext-tables:4.6.2")
    implementation("io.noties.markwon:linkify:4.6.2")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("androidx.room:room-runtime:2.8.4")
    ksp("androidx.room:room-compiler:2.8.4")
    implementation("androidx.datastore:datastore-preferences:1.2.1")
}

android {
    namespace = "ru.bergen.amadeus"
    compileSdk = 37

    defaultConfig {
        applicationId = "ru.bergen.amadeus"
        minSdk = 26
        targetSdk = 37
        val version = providers.gradleProperty("appVersion").getOrElse("0.1.1")
        require(version.matches(Regex("[0-9]{1,3}\\.[0-9]{1,2}\\.[0-9]{1,2}")))
        val (major, minor, patch) = version.split('.').map { it.toInt() }
        versionCode = major * 10000 + minor * 100 + patch
        versionName = version
    }

    if (providers.gradleProperty("otaTest").orNull == "true") {
        buildTypes.named("release") {
            applicationIdSuffix = ".otatest"
            signingConfig = signingConfigs.getByName("debug")
            manifestPlaceholders["appLabel"] = "Amadeus OTA"
        }
    }
    defaultConfig.manifestPlaceholders["appLabel"] = "@string/app_name"
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.compose.material3:material3:1.3.2")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.0")
    implementation("androidx.navigation:navigation-compose:2.10.2")
}
