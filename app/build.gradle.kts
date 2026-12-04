
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val mapTilerApiKey = System.getenv("MAPTILER_API_KEY") ?: ""

android {
    namespace = "com.gpsmock.location"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.gpsmock.location"
        minSdk = 23
        targetSdk = 35
        versionCode = 2
        versionName = "2.0"

        buildConfigField(
            "String",
            "MAPTILER_API_KEY",
            "\"$mapTilerApiKey\""
        )
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("org.osmdroid:osmdroid-android:6.1.20")
}
