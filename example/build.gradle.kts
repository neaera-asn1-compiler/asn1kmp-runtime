plugins {
    kotlin("jvm") version "2.3.21"
    application
}

repositories {
    mavenCentral()
}

dependencies {
    implementation("asn1kmp:asn1kmp-runtime")
}

application {
    mainClass = "ExampleKt"
}
