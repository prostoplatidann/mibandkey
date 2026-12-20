import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val signingFile = System.getenv("BANDKEY_KEYSTORE_FILE")
val signingStorePassword = System.getenv("BANDKEY_STORE_PASSWORD")
val signingKeyPassword = System.getenv("BANDKEY_KEY_PASSWORD")
val signingAlias = System.getenv("BANDKEY_KEY_ALIAS")
val hasSigning = !signingFile.isNullOrBlank() && !signingStorePassword.isNullOrBlank() &&
    !signingKeyPassword.isNullOrBlank() && !signingAlias.isNullOrBlank()

android {
    namespace = "ru.meshup.bandkey"
    compileSdk = 36

    defaultConfig {
        applicationId = "ru.meshup.bandkey"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"
    }

    signingConfigs {
        if (hasSigning) {
            create("release") {
                storeFile = file(signingFile!!)
                storePassword = signingStorePassword
                keyAlias = signingAlias
                keyPassword = signingKeyPassword
            }
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = if (hasSigning) signingConfigs.getByName("release")
            else signingConfigs.getByName("debug")
        }
    }

    buildFeatures {
        aidl = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
}