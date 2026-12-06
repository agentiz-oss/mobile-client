import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

/**
 * What every Agentiz app shares, and nothing of the host: the mobile API client and its DTOs, the
 * stored session and cache, the string tables, the formatters, the markdown / diff / JSON models,
 * and the screens more than one app opens — a task and a run are reachable from the inbox, from the
 * run board and from a project, and are one piece of code for all three.
 *
 * Drawn with Superizer's ui-kit only. Never depends on `superizer:host` or on an app.
 */
plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.kotlinxSerialization)
    alias(libs.plugins.sqldelight)
}

kotlin {
    androidTarget { compilerOptions { jvmTarget.set(JvmTarget.JVM_11) } }
    jvm("desktop")
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs { browser() }
    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonMain.dependencies {
            api(libs.superizer.core)
            api(libs.superizer.ui.theme)
            api(libs.superizer.ui)
            api(libs.superizer.ui.kit)
            api(libs.compose.runtime)
            api(libs.compose.foundation)
            api(libs.compose.ui)
            api(libs.kotlinx.coroutines.core)
            api(libs.kotlinx.serialization.json)
            api(libs.ktor.client.core)
            implementation(libs.ktor.client.content.negotiation)
            implementation(libs.ktor.serialization.kotlinx.json)
            // Generated Database/Queries classes from the .sq schema live in commonMain regardless of
            // target; only android/iOS open a SQLite driver against them (see LocalCache), but the
            // runtime types they are built on have to resolve everywhere, wasmJs included.
            implementation(libs.sqldelight.runtime)
        }
        androidMain.dependencies {
            implementation(libs.androidx.activity.compose)
            implementation(libs.ktor.client.okhttp)
            implementation(libs.sqldelight.android.driver)
        }
        val desktopMain by getting
        desktopMain.dependencies {
            implementation(libs.ktor.client.okhttp)
        }
        iosMain.dependencies {
            implementation(libs.ktor.client.darwin)
            implementation(libs.sqldelight.native.driver)
        }
        wasmJsMain.dependencies {
            implementation(libs.ktor.client.js)
        }
        val desktopTest by getting
        desktopTest.dependencies {
            implementation(kotlin("test"))
            implementation(compose.desktop.currentOs)
            implementation(libs.compose.ui.test)
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.superizer.testing)
        }
    }
}

sqldelight {
    databases {
        // Backs LocalCache on android/iOS only — a single key/value table, not a relational schema.
        create("AppDatabase") {
            packageName.set("com.example.app.data.db")
        }
    }
}

android {
    namespace = "com.example.app.shared"
    compileSdk = libs.versions.androidCompileSdk.get().toInt()
    defaultConfig { minSdk = libs.versions.androidMinSdk.get().toInt() }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}
