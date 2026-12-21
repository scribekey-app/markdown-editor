// The Android editor: Compose styling, input transformations and gestures over the core's parse.
import dev.detekt.gradle.Detekt

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.detekt)
}

android {
    namespace = "app.scribekey.markdown.editor"
    compileSdk {
        version = release(libs.versions.compile.sdk.release.get().toInt()) {
            minorApiLevel = libs.versions.compile.sdk.minor.get().toInt()
        }
    }
    defaultConfig {
        minSdk = libs.versions.min.sdk.get().toInt()
    }
    buildFeatures {
        compose = true
    }
    lint {
        abortOnError = true
        htmlReport = true
        xmlReport = true
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

kotlin {
    jvmToolchain(21)
}

detekt {
    buildUponDefaultConfig.set(true)
    config.from(rootProject.files("config/detekt/detekt.yml"))
    baseline.set(file("detekt-baseline.xml"))
}

tasks.withType<Detekt>().configureEach {
    exclude("**/build/generated/**", "**/generated/**")
    reports {
        html.required.set(true)
        checkstyle.required.set(true)
    }
}

dependencies {
    api(project(":core"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.foundation)
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    testImplementation(libs.junit)
}
