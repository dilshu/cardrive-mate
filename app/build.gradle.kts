import java.io.FileInputStream
import java.security.KeyStore
import java.util.Collections

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "org.mdchub.cardrivemate"
    compileSdk = 35

    defaultConfig {
        applicationId = "org.mdchub.cardrivemate"
        minSdk = 29
        targetSdk = 35
        val ciRunNumber = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
        versionCode = ciRunNumber
        versionName = "1.0.$ciRunNumber"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    val releaseKeystoreFile = rootProject.file("keystore.p12")
    val keystorePass = System.getenv("SIGNING_KEYSTORE_PASSWORD")
    val keyAliasEnv = System.getenv("SIGNING_KEY_ALIAS")
    val keyPass = System.getenv("SIGNING_KEY_PASSWORD")
    val resolvedKeyAlias: String? = if (
        releaseKeystoreFile.exists() &&
        !keystorePass.isNullOrBlank()
    ) {
        runCatching {
            val ks = KeyStore.getInstance("PKCS12")
            FileInputStream(releaseKeystoreFile).use { ks.load(it, keystorePass.toCharArray()) }
            val aliases = Collections.list(ks.aliases())
            when {
                !keyAliasEnv.isNullOrBlank() && aliases.contains(keyAliasEnv) && ks.isKeyEntry(keyAliasEnv) -> keyAliasEnv
                else -> aliases.firstOrNull { ks.isKeyEntry(it) }
            }
        }.getOrNull()
    } else {
        null
    }
    val hasReleaseKeystore = !resolvedKeyAlias.isNullOrBlank() &&
        !keystorePass.isNullOrBlank() &&
        !keyPass.isNullOrBlank()

    signingConfigs {
        if (hasReleaseKeystore) {
            create("release") {
                storeFile = releaseKeystoreFile
                storePassword = keystorePass
                keyAlias = resolvedKeyAlias
                keyPassword = keyPass
            }
        }
    }

    flavorDimensions += "securityMode"
    productFlavors {
        create("bankingSafe") {
            dimension = "securityMode"
            buildConfigField("boolean", "MOCK_LOCATION_ENABLED", "false")
            buildConfigField("String", "FLAVOR_LABEL", "\"Banking-Safe (Hand / Standard)\"")
        }
        create("mockGpsBridge") {
            dimension = "securityMode"
            applicationIdSuffix = ".carbridge"
            versionNameSuffix = "-carbridge"
            buildConfigField("boolean", "MOCK_LOCATION_ENABLED", "true")
            buildConfigField("String", "FLAVOR_LABEL", "\"Mock GPS Bridge (ZmBIZI Z2 Car)\"")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = if (hasReleaseKeystore) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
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
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)

    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)
    implementation(libs.play.services.location)

    debugImplementation(libs.androidx.ui.tooling)

    testImplementation(libs.junit)
}
