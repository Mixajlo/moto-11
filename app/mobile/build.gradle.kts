plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "io.github.mixajlo.moto11"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.mixajlo.moto11"
        minSdk = 26
        targetSdk = 35
        versionCode = 3
        versionName = "0.3.0-ui"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    // Android for Cars App Library: the templates Android Auto draws on the Venbas screen.
    implementation("androidx.car.app:app:1.7.0")

    // Phone/tablet screens: Jetpack Compose + Material 3 (one app, layout by screen width).
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    // JVM unit tests (StatusCodecTest: the BLE byte format matches the firmware).
    testImplementation("junit:junit:4.13.2")
}
