import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    api(libs.coroutines.core)
    api(libs.serialization.json)
    api(libs.okhttp)
    implementation(libs.smbj)
    implementation(libs.kuromoji.ipadic)

    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
}

tasks.test {
    // SMB integration test runs only when SMB_TEST_URL etc. are set (see SmbFileSystemIntegrationTest).
    environment("SMB_TEST_URL", System.getenv("SMB_TEST_URL") ?: "")
    environment("SMB_TEST_USER", System.getenv("SMB_TEST_USER") ?: "")
    environment("SMB_TEST_PASSWORD", System.getenv("SMB_TEST_PASSWORD") ?: "")
}
