import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose)
}

// Release signing is read from a file outside the repo; without it the release APK stays unsigned.
// Keys: storeFile, storePassword, keyAlias, keyPassword.
val signingFile = file(
    providers.gradleProperty("autoearphone.signing").orNull
        ?: "${System.getProperty("user.home")}/keystores/autoearphone/keystore.properties",
)
val signing = signingFile.takeIf { it.isFile }?.let { f -> Properties().apply { f.inputStream().use(::load) } }

android {
    namespace = "com.kurulabs.autoearphone"
    compileSdk {
        version = release(36) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.kurulabs.autoearphone"
        minSdk = 31 // BLUETOOTH_CONNECT, AttributionSource
        targetSdk = 36
        versionCode = 2
        versionName = "0.2"
    }

    if (signing != null) {
        signingConfigs {
            create("release") {
                storeFile = file(signing.getProperty("storeFile"))
                storePassword = signing.getProperty("storePassword")
                keyAlias = signing.getProperty("keyAlias")
                keyPassword = signing.getProperty("keyPassword")
            }
        }
        buildTypes.getByName("release").signingConfig = signingConfigs.getByName("release")
    }

    buildFeatures {
        aidl = true
        compose = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)
    testImplementation(libs.junit)
}
