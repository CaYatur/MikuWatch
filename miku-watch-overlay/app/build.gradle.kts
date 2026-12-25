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
        versionCode = 21
        versionName = "0.7.0"
    }

    // The release workflow hands over the key from the repository secrets; nothing about it is in the code.
    val keystore = System.getenv("SIGNING_KEYSTORE_FILE")
    if (!keystore.isNullOrEmpty()) {
        signingConfigs.create("release") {
            storeFile = file(keystore)
            storePassword = System.getenv("SIGNING_STORE_PASSWORD")
            keyAlias = System.getenv("SIGNING_KEY_ALIAS")
            keyPassword = System.getenv("SIGNING_KEY_PASSWORD")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // without the secrets the APK stays unsigned instead of getting a throw-away key
            signingConfig = signingConfigs.findByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    testOptions {
        // MikuController only touches a few android.graphics stubs; let them return defaults on the JVM
        unitTests.isReturnDefaultValues = true
        unitTests.all { it.testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL } }
    }
}

dependencies {
    // Wear OS tile (Miku on/off)
    implementation("androidx.wear.tiles:tiles:1.4.1")
    implementation("androidx.wear.protolayout:protolayout:1.2.1")
    implementation("androidx.concurrent:concurrent-futures:1.2.0")

    testImplementation("junit:junit:4.13.2")
}
