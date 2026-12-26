plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    android {
        namespace = "org.cy.qna.shared"
        compileSdk {
            version = release(37) { minorApiLevel = 2 }
        }
        minSdk = 36
        androidResources.enable = true
        withHostTestBuilder {}.configure {}
    }

    sourceSets {
        commonMain.dependencies {
            implementation(libs.compose.foundation)
            implementation(compose.components.resources)
            implementation(libs.miuix.glass)
            implementation(libs.miuix.icons.symbol)
            implementation(libs.miuix.ui)
            implementation(libs.miuix.preference)
            implementation(libs.miuix.nav)
            implementation(libs.miuix.material)
            implementation(libs.miuix.blur)
            implementation(libs.miuix.squircle)
            implementation(libs.markdown)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.kotlinx.coroutines)
            implementation(libs.androidx.collection)
            implementation(libs.androidx.sqlite)
            implementation(libs.androidx.viewmodelCore)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
    }
}

compose.resources {
    packageOfResClass = "org.cy.qna"
    customDirectory("commonMain", provider { layout.projectDirectory.dir("src/commonMain/res") })
}

tasks.withType<Test>().configureEach {
    inputs.dir(rootProject.file("content"))
}
