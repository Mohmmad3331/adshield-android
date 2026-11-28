plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    signingConfigs {
        create("fixed") {
            storeFile = rootProject.file("keystore/adshield.jks")
            storePassword = "adshield123"
            keyAlias = "adshield"
            keyPassword = "adshield123"
        }
    }
    namespace = "com.adshield.app"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.adshield.app"
        minSdk = 24
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildTypes {
        getByName("debug") { signingConfig = signingConfigs.getByName("fixed") }
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("com.google.zxing:core:3.5.3")
}
