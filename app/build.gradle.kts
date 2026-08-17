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
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.activity:activity-compose:1.8.0")
    implementation("androidx.compose.ui:ui:1.6.0")
    implementation("androidx.compose.ui:ui-graphics:1.6.0")
    implementation("androidx.compose.material3:material3:1.2.0")
    
    // Kotlin Coroutines for our background UDP networking
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
    
    // Testing dependencies (where your lint error was originating)
    testImplementation("junit:junit:4.13.2")
    // Android ships org.json as a stub that throws in unit tests. The layout parser is
    // pure logic worth testing off-device, so put a real implementation on the test
    // classpath rather than mocking every call.
    testImplementation("org.json:json:20240303")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4:1.6.0")
    debugImplementation("androidx.compose.ui:ui-tooling:1.6.0")
}