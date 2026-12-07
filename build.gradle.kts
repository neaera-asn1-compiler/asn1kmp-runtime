plugins {
    kotlin("multiplatform") version "2.3.21"
    id("org.jetbrains.kotlinx.kover") version "0.9.11"
}

group = "asn1kmp"
version = "1.0"

repositories {
    mavenCentral()
}

kotlin {
    jvmToolchain(21)

    jvm()
    js {
        nodejs()
    }
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs {
        nodejs()
    }
    // The targets that count are jvm, js and wasmJs.  The code is common code, so the native ones
    // can be turned on, but they aren't built or tested: the Apple ones need a Mac
    //linuxX64()
    //mingwX64()
    //macosArm64()
    //iosArm64()
    //iosSimulatorArm64()

    sourceSets {
        commonMain.dependencies {
            api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}

// Tells readTestResource on Node where the test resources are
val testResources: Directory = layout.projectDirectory.dir("src/commonTest/resources")
tasks.withType<org.jetbrains.kotlin.gradle.targets.js.testing.KotlinJsTest>().configureEach {
    inputs.dir(testResources)
    environment("ASN1KMP_TEST_RESOURCES", testResources.asFile.absolutePath)
}

// At least 90% line coverage, measured on the JVM
kover {
    reports {
        verify {
            rule {
                minBound(90)
            }
        }
    }
}
