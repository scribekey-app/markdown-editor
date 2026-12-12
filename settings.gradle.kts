// The Markdown editor on its own (ADR 0056, decision 7; #2092 dry run): the Kotlin core and the
// Android editor. A Swift editor joins later as a Swift package beside them.
pluginManagement {
    repositories {
        gradlePluginPortal()
        google()
        mavenCentral()
    }
}
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "markdown-editor"

include(":core")
include(":editor-android")
