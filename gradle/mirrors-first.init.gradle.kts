// Puts Google's Maven and Google's mirror of Maven Central ahead of the project's repositories.
//
// Used by CI (`--init-script gradle/mirrors-first.init.gradle.kts` in every workflow that runs
// Gradle). Shared Unraid egress can receive HTTP 429 from repo.maven.apache.org and the plugin
// portal, and Gradle fails the build instead of falling through to the next repository.
// The project's own repositories stay behind the mirrors, so nothing resolves differently locally.
beforeSettings {
    val mirrorsFirst: RepositoryHandler.() -> Unit = {
        maven {
            name = "GoogleFirst"
            url = uri("https://dl.google.com/dl/android/maven2/")
        }
        maven {
            name = "CentralMirror"
            url = uri("https://maven-central.storage-download.googleapis.com/maven2/")
        }
    }
    pluginManagement.repositories.mirrorsFirst()
    dependencyResolutionManagement.repositories.mirrorsFirst()
}
