plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "dev.zzubiromer"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.zzubiromer"
        minSdk = 29
        targetSdk = 35
        versionCode = 78
        versionName = "0.78"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
        // For an Android Auto deck, parked only: see src/deck/AndroidManifest.xml. Built with assembleDeck.
        create("deck") {
            initWith(getByName("debug"))
            versionNameSuffix = "-deck"
            matchingFallbacks += "debug"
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
    }

    testOptions {
        unitTests.isReturnDefaultValues = true // android.util.Log in JVM tests
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    // Prolific, FTDI, CH340, CP210x and CDC USB-to-serial adapters (external sensors). MIT licence.
    implementation("com.github.mik3y:usb-serial-for-android:3.8.1")

    testImplementation("junit:junit:4.13.2")
}
