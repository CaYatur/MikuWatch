plugins {
    id("com.android.application")
}

android {
    namespace = "com.cayadev.cayawatchface"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.cayadev.cayawatchface"
        minSdk = 33
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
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
