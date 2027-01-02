plugins {
    id("org.jetbrains.kotlin.jvm")
}

dependencies {
    api(project(":sdk:core"))
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
}
