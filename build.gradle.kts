plugins {
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.compose.compiler) apply false
    alias(libs.plugins.detekt) apply false
}

// The coordinates a consuming build substitutes (ScribeKey's composite build, #2092). The group is a
// placeholder until the repository has its name and owner.
allprojects {
    group = "app.scribekey.markdown"
    version = "0.0.0-dryrun"
}
