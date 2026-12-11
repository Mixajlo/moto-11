plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "io.github.mixajlo.moto11"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.mixajlo.moto11"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0-poc"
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
}

dependencies {
    // Android for Cars App Library: the templates Android Auto draws on the Venbas screen.
    implementation("androidx.car.app:app:1.7.0")
}
