plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.serialization")
}

dependencies {
    api(project(":sdk:core"))
    api(project(":sdk:chaoxing"))
    api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
}
