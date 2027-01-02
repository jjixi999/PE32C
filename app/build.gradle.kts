plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.phoneesp32.app"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.phoneesp32.app"
        minSdk = 26
        targetSdk = 34
        versionCode = 4
        versionName = "1.1"
    }
    buildFeatures { compose = true }
    buildTypes {
        release {
            isMinifyEnabled = false
            // For personal sideloading only. Use your own keystore to publish.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("com.github.mik3y:usb-serial-for-android:3.8.1")
    testImplementation("junit:junit:4.13.2")
}

// Lets CI point tests at the built firmware ZIPs and at an emulated chip.
tasks.withType<Test>().configureEach {
    listOf("PE32C_FIRMWARE_DIR", "PE32C_QEMU").forEach { name -> System.getenv(name)?.let { environment(name, it) } }
    outputs.upToDateWhen { false }
}
