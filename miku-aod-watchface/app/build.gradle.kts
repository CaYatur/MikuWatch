plugins {
    id("com.android.application")
}

android {
    namespace = "com.cayadev.mikuwatchface"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.cayadev.mikuwatchface"
        minSdk = 33 // Watch Face Format requires Wear OS 4+
        targetSdk = 34
        versionCode = 3
        versionName = "2.0.1"
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }
}
