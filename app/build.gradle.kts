import org.gradle.api.tasks.bundling.Compression
import org.gradle.api.tasks.bundling.Tar

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.devtools.ksp")
}

android {
    namespace = "com.ghosttap"
    compileSdk = 34

    // The canonical VNIC sources remain in the Android app source tree until
    // the shared :vnic-core module receives their verified portable source set.
    // Do not exclude them here: :vnic-core currently contains tests but no main sources.

    defaultConfig {
        applicationId = "com.ghosttap"
        minSdk = 26
        targetSdk = 34
        versionCode = 29
        versionName = "1.26"


        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    ndkVersion = "27.2.12479018"
    // The embedded C6 simulator ships native libraries for both supported
    // Android ARM process ABIs; avoid packaging incompatible partial ABIs.
    defaultConfig {
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }


    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/c6/CMakeLists.txt")
            version = "3.22.1"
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
        aidl = true
    }
    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.14"
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}


// Package the Termux VNIC host as a declared Gradle-generated Android asset.
// This makes the archive an explicit input to the Android asset merge.
val packageTermuxVnicHostAsset by tasks.registering(Tar::class) {
    dependsOn(":termux-host:installDist")
    archiveFileName.set("ghosttap-termux-vnic-host.tar.gz")
    compression = Compression.GZIP
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
    destinationDirectory.set(layout.buildDirectory.dir("generated/termuxHostAssets"))
    from(project(":termux-host").layout.buildDirectory.dir("install/termux-host"))
}

android.sourceSets.getByName("main").assets.srcDir(
    layout.buildDirectory.dir("generated/termuxHostAssets")
)

// Android variant tasks are created lazily by the Android Gradle Plugin.
// Configure the matching task when it appears instead of looking it up
// during project configuration, when mergeDebugAssets may not exist yet.
tasks.configureEach {
    if (name == "mergeDebugAssets") {
        dependsOn(packageTermuxVnicHostAsset)
    }
}

dependencies {
    implementation(project(":vnic-core"))
    val composeBom = platform("androidx.compose:compose-bom:2024.06.00")

    // Official Shizuku API and provider (MIT licensed).
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.4")
    implementation("androidx.activity:activity-compose:1.9.1")
    implementation("androidx.navigation:navigation-compose:2.7.7")
    implementation("androidx.compose.ui:ui")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    // Supplies the Android View theme parent used by Theme.GhostTap in themes.xml.
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    // Public KiwiSDR WebSocket transport.
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.6.3")

    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")

    // Encrypted storage for the saved Thinking Engine key (IntelSettings):
    // AndroidX Security, AES256-SIV key encryption + AES256-GCM value
    // encryption, key material in the Android Keystore.
    implementation("androidx.security:security-crypto:1.1.0-alpha06")

    // Visual Intel: CameraX live preview + capture, ML Kit offline OCR + barcodes.
    implementation("androidx.camera:camera-camera2:1.3.4")
    implementation("androidx.camera:camera-lifecycle:1.3.4")
    implementation("androidx.camera:camera-view:1.3.4")
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("com.google.mlkit:barcode-scanning:17.2.0")

    // Scripted capabilities: Rhino JS interpreter (sandboxed, no Java access).
    // minSdk 26 => multidex is native, no extra flag needed.
    implementation("org.mozilla:rhino:1.7.14")

    testImplementation("junit:junit:4.13.2")
    // Real org.json for JVM tests; android.jar exposes a throwing stub.
    testImplementation("org.json:json:20240303")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
    androidTestImplementation(composeBom)
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
