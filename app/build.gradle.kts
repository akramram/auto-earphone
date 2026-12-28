plugins {
    alias(libs.plugins.android.application)
}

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
        versionCode = 1
        versionName = "0.1"
    }

    buildFeatures {
        aidl = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)
    testImplementation(libs.junit)
}
