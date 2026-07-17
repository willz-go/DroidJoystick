plugins {
    id("com.android.application") version "8.3.2"
    id("org.jetbrains.kotlin.android") version "1.9.24"
}

android {
    namespace = "com.joystick.sender"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.joystick.sender"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    
    kotlinOptions {
        jvmTarget = "17"
    }

    // 1. Enable Jetpack Compose
    buildFeatures {
        compose = true
    }

    // 2. Set the Compose Compiler to match your Kotlin 1.9.24 version
    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.14"
    }
}

dependencies {
    // Force Gradle and the Linter to use the specific local stdlib, ignoring SDKMAN!
    implementation("org.jetbrains.kotlin:kotlin-stdlib:1.9.24")
    // Kotlin Coroutines for our background UDP networking
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
    implementation("androidx.core:core-ktx:1.12.0")

    // 3. Jetpack Compose Dependencies
    val composeBom = platform("androidx.compose:compose-bom:2024.04.01")
    implementation(composeBom)
    implementation("androidx.activity:activity-compose")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
}