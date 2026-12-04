import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.aymanhussein.personalassistant"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.aymanhussein.personalassistant"
        minSdk = 26
        targetSdk = 35
        versionCode = 13
        versionName = "1.3"
    }

    // CI passes a stable keystore through environment variables (stored as GitHub secrets, never in the repo)
    // so every build is signed with the same key and updates install over each other.
    val ciKeystore = System.getenv("PA_KEYSTORE_PATH")
    if (ciKeystore != null) {
        signingConfigs.getByName("debug") {
            storeFile = file(ciKeystore)
            storePassword = System.getenv("PA_KEYSTORE_PASSWORD")
            keyAlias = "pa"
            keyPassword = System.getenv("PA_KEYSTORE_PASSWORD")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.06.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.security:security-crypto:1.1.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20231013")
}
