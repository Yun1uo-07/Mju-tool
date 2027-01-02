pluginManagement {
    repositories {
        // 官方仓库放前面：CI 上阿里云镜像偶尔 502，Gradle 遇到 5xx 不会自动换下一个仓库，
        // 会把整次构建判死。镜像留作兜底，本地该走缓存还是走缓存。
        google()
        mavenCentral()
        gradlePluginPortal()
        maven("https://maven.aliyun.com/repository/google")
        maven("https://maven.aliyun.com/repository/gradle-plugin")
        maven("https://maven.aliyun.com/repository/public")
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven("https://maven.aliyun.com/repository/google")
        maven("https://maven.aliyun.com/repository/public")
    }
}

rootProject.name = "MjuCampus"
include(
    ":core:design",
    ":sdk:core",
    ":sdk:cas",
    ":sdk:passcode",
    ":sdk:electricity",
    ":sdk:water",
    ":sdk:charger",
    ":sdk:laundry",
    ":sdk:jwgl",
    ":sdk:chaoxing",
    ":sdk:library",
    ":sdk:ai",
    ":app"
)
