plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "it.digitek.traduttore"
    compileSdk = 36

    defaultConfig {
        applicationId = "it.digitek.traduttore"
        minSdk = 26
        targetSdk = 36
        versionCode = (System.getenv("VERSION_CODE") ?: "1").toInt()
        versionName = "1.0"

        // Play Integrity: numero progetto Google Cloud collegato all'app in Play Console
        // (Play Console -> Verifica app -> Integrità app -> "Numero progetto Cloud").
        buildConfigField("long", "CLOUD_PROJECT_NUMBER", "0L")
        // URL della funzione server che verifica il token (vedi /server).
        buildConfigField("String", "INTEGRITY_VERIFY_URL", "\"https://TUA-FUNZIONE.example.com/verify\"")
        // Interruttore del controllo anti-copia: spento per i test, da accendere prima di pubblicare
        // (variabile d'ambiente INTEGRITY_CHECK_ENABLED=true, vedi anche il workflow GitHub).
        buildConfigField("boolean", "INTEGRITY_CHECK_ENABLED", System.getenv("INTEGRITY_CHECK_ENABLED") ?: "false")
    }

    // Firma di release: i dati arrivano da variabili d'ambiente (GitHub Secrets), mai dal repository.
    val keystorePath: String? = System.getenv("KEYSTORE_FILE")
    signingConfigs {
        if (keystorePath != null) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (keystorePath != null) {
                signingConfig = signingConfigs.getByName("release")
            }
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
        viewBinding = true
        buildConfig = true
    }

    flavorDimensions += "versione"
    productFlavors {
        create("full") {
            dimension = "versione"
            buildConfigField("int", "TRIAL_SECONDS", "0")
            resValue("string", "app_name", "Traduttore Simultaneo")
        }
        create("trial") {
            dimension = "versione"
            applicationIdSuffix = ".prova"
            versionNameSuffix = "-prova"
            buildConfigField("int", "TRIAL_SECONDS", "30")
            resValue("string", "app_name", "Traduttore (prova 30s)")
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    // Azure Speech SDK (Speech Translation + Language ID)
    implementation("com.microsoft.cognitiveservices.speech:client-sdk:1.48.2")
    implementation("com.google.android.play:integrity:1.4.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
}
