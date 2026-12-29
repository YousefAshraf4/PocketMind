plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}
// Runs the real agent with a real model on a computer. See README.md.
kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    sourceSets["main"].kotlin.srcDir("../app/src/main/kotlin/com/pocketmind/app/engine")
}
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
dependencies {
    implementation(project(":core"))
    implementation(libs.litertlm.jvm)
}
application { mainClass.set("com.pocketmind.modelcheck.MainKt") }
