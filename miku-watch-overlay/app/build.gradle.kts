plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.cayadev.mikuwatch"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.cayadev.mikuwatch"
        minSdk = 30
        targetSdk = 34
        versionCode = 19
        versionName = "0.5.5"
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
