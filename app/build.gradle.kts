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
        vectorDrawables { useSupportLibrary = true }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    ndkVersion = "27.2.12479018"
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
    kotlinOptions { jvmTarget = "17" }

    buildFeatures {
        compose = true
        aidl = true
    }
    composeOptions { kotlinCompilerExtensionVersion = "1.5.14" }
    packaging {
        resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    }
}

// The workflow creates this archive after building the Termux host. Copy it into
// a dedicated generated Android asset source directory before asset merging.
val termuxVnicHostArchive = rootProject.file("app/src/main/assets/ghosttap-termux-vnic-host.tar.gz")
val stageTermuxVnicHostAsset = tasks.register<Copy>("stageTermuxVnicHostAsset") {
    from(termuxVnicHostArchive)
    into(layout.buildDirectory.dir("generated/ghosttapVnicAssets"))
    // The archive is generated into the default assets directory by CI. Move
    // its packaged copy to the generated source set so Android sees one copy.
    doLast {
        check(layout.buildDirectory.file("generated/ghosttapVnicAssets/ghosttap-termux-vnic-host.tar.gz").get().asFile.isFile) {
            "Termux VNIC host archive was not staged"
        }
        check(termuxVnicHostArchive.delete()) {
            "Could not remove the duplicate source-set copy of the staged VNIC archive"
        }
    }
}
android.sourceSets.getByName("main").assets.srcDir(
    layout.buildDirectory.dir("generated/ghosttapVnicAssets")
)
tasks.named("preBuild").configure {
    dependsOn(stageTermuxVnicHostAsset)
}

dependencies {
    implementation(project(":vnic-core"))
    val composeBom = platform("androidx.compose:compose-bom:2024.06.00")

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
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.6.3")

    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")

    implementation("androidx.security:security-crypto:1.1.0-alpha06")

    implementation("androidx.camera:camera-camera2:1.3.4")
    implementation("androidx.camera:camera-lifecycle:1.3.4")
    implementation("androidx.camera:camera-view:1.3.4")
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("com.google.mlkit:barcode-scanning:17.2.0")

    implementation("org.mozilla:rhino:1.7.14")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
    androidTestImplementation(composeBom)
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
