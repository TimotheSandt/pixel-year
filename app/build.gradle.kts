plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

android {
    namespace = "fr.timothesandt.pixelyear"
    compileSdk {
        // Compose 1.13 exige au moins l'API 37.1.
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "fr.timothesandt.pixelyear"
        minSdk = 26
        targetSdk = 37
        versionCode = 2
        versionName = "1.0.0"
        // L'IA et la carte ont du code natif, plus de 30 Mo par architecture. Un téléphone 32 bits s'en passe : l'app y dit
        // que ces deux-là manquent, et le reste marche. Pour l'émulateur d'un PC : -Pemulateur.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") + if (providers.gradleProperty("emulateur").isPresent) listOf("x86_64") else emptyList() }
    }

    // Clé de la release, donnée par l'environnement (voir release.yml). Sans elle, l'APK release reste non signé.
    val keystore = providers.environmentVariable("PIXEL_YEAR_KEYSTORE").orNull
    if (keystore != null) {
        fun required(name: String) = providers.environmentVariable(name).orNull ?: error("$name manque pour signer la release")
        signingConfigs.create("release") {
            storeFile = file(keystore)
            storePassword = required("PIXEL_YEAR_KEYSTORE_PASSWORD")
            keyAlias = required("PIXEL_YEAR_KEY_ALIAS")
            keyPassword = required("PIXEL_YEAR_KEY_PASSWORD")
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
        }
    }

    androidResources {
        // La carte lit ces archives par morceaux : compressées, il faudrait tout dérouler à chaque case.
        noCompress += "pmtiles"
    }

    packaging {
        jniLibs.excludes += "lib/armeabi-v7a/libmaplibre.so"
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        warningsAsErrors = true
        // Une nouvelle version publiée ailleurs ne doit pas casser la CI.
        disable += listOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion")
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all { it.maxParallelForks = 2 }
    }
}

kotlin {
    compilerOptions {
        allWarningsAsErrors = true
    }
}

room {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.health.connect)
    implementation(libs.androidx.exifinterface)
    implementation(libs.maplibre)
    // Déjà dans MapLibre, à cette version : pour lui refuser le réseau, ou ne lui ouvrir que la carte en ligne.
    implementation(libs.okhttp)
    implementation(libs.litertlm)
    ksp(libs.androidx.room.compiler)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
