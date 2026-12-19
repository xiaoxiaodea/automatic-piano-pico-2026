pluginManagement {
    val sdkMavenUrl = "https://artifact.bytedance.com/repository/Volcengine"
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
        if (!sdkMavenUrl.isNullOrBlank()) {
            maven {
                url = uri(sdkMavenUrl)
                name = "SpatialSdkRepo"
            }
        }
    }
}
dependencyResolutionManagement {
    val sdkMavenUrl = "https://artifact.bytedance.com/repository/Volcengine"
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        if (!sdkMavenUrl.isNullOrBlank()) {
            maven {
                url = uri(sdkMavenUrl)
                name = "SpatialSdkRepo"
            }
        }
    }
}

rootProject.name = "automatic_piano_pico"
include(":app")
