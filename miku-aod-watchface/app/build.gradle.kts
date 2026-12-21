plugins {
    id("com.android.application")
}

android {
    namespace = "com.cayadev.mikuwatchface"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.cayadev.mikuwatchface"
        minSdk = 33 // Watch Face Format requires Wear OS 4+
        targetSdk = 35
        versionCode = 4
        versionName = "2.0.2"
    }

    buildTypes {
        debug {
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = false
        }
        release {
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }
}
