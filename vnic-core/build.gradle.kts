plugins {
    id("org.jetbrains.kotlin.jvm")
}

kotlin {
    jvmToolchain(17)
    sourceSets {
        main {
            // Transitional single-source ownership: these portable files are
            // compiled here and excluded from :app, so Android and the future
            // Termux host consume one class implementation, not copies.
            kotlin.srcDir("../app/src/main/java")
            kotlin.include("com/ghosttap/core/CapabilityComposition.kt")
            kotlin.include(
                "com/ghosttap/core/vnic/Mt19937.kt",
                "com/ghosttap/core/vnic/Blake2b.kt",
                "com/ghosttap/core/vnic/VnicDiagnostic.kt"
            )
            kotlin.include(
                "com/ghosttap/core/vnic/VnicCore.kt",
                "com/ghosttap/core/vnic/VnicMemory.kt",
                "com/ghosttap/core/vnic/VnicMesh.kt",
                "com/ghosttap/core/vnic/VnicBringUp.kt",
                "com/ghosttap/core/vnic/VnicReasoning.kt",
                "com/ghosttap/core/vnic/VnicResearch.kt",
                "com/ghosttap/core/vnic/VnicArgumentResolver.kt"
            )
        }
    }
}

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.8.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.8.1")
}
