plugins {
    id("org.jetbrains.kotlin.jvm")
    application
}

kotlin {
    jvmToolchain(17)
}

application {
    mainClass.set("com.ghosttap.termuxhost.MainKt")
}

dependencies {
    implementation(project(":vnic-core"))
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.8.1")
    implementation("org.json:json:20240303")
    implementation("com.h2database:h2:2.2.224")
    testImplementation("junit:junit:4.13.2")
}
