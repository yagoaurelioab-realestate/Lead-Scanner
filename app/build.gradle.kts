plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.yourkeys.leadscanner"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.yourkeys.leadscanner"
        minSdk = 26
        targetSdk = 34
        versionCode = 11
        versionName = "1.5.1"
    }

    // Chave fixa: todas as versões saem com a mesma assinatura,
    // então o APK novo instala por cima do antigo sem desinstalar.
    signingConfigs {
        getByName("debug") {
            storeFile = file("leadscanner.keystore")
            storePassword = "leadscanner"
            keyAlias = "leadscanner"
            keyPassword = "leadscanner"
        }
    }

    buildTypes {
        getByName("debug") {
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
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
