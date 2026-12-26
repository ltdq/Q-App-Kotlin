plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.kmp) apply false
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.compose.compiler) apply false
    alias(libs.plugins.compose.multiplatform) apply false
}

val ktlint =
    configurations.create("ktlint") {
        attributes.attribute(Bundling.BUNDLING_ATTRIBUTE, objects.named(Bundling.SHADOWED))
    }

dependencies {
    ktlint(libs.ktlint)
}

for (name in listOf("ktlintCheck", "ktlintFormat")) {
    tasks.register<JavaExec>(name) {
        group = "verification"
        description =
            if (name == "ktlintFormat") "Formats Kotlin sources and Gradle scripts." else "Checks Kotlin sources and Gradle scripts."
        classpath = ktlint
        mainClass.set("io.github.ktlint.core.Main")
        if (name == "ktlintFormat") args("-F")
        args("*.gradle.kts", "*/build.gradle.kts", "*/src/**/*.kt")
    }
}
