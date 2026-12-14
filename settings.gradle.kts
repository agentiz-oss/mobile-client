rootProject.name = "Agentiz"

pluginManagement {
    repositories {
        google {
            mavenContent {
                includeGroupAndSubgroups("androidx")
                includeGroupAndSubgroups("com.android")
                includeGroupAndSubgroups("com.google")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

/**
 * Superizer — the host framework and the UI kit the whole app is drawn with — from its sources when a
 * checkout is at hand, as RestoApp touch does: a `superizer` link in this directory (git ignores it)
 * wins over `../superizer`, and `SUPERIZER_DIR` over both. Build files always write Maven coordinates
 * (`cx.m42.superizer:core:…`), so without a checkout — or with `SUPERIZER_FROM_MAVEN=1`, which is how
 * CI builds — the same text resolves to the released version in `gradle/libs.versions.toml`, from
 * mavenLocal or from Superizer's GitHub Packages.
 */
val superizerFromMaven = System.getenv("SUPERIZER_FROM_MAVEN") == "1"
val superizerDir = listOfNotNull(
    System.getenv("SUPERIZER_DIR")?.let { file(it) },
    file("superizer"),
    file("../superizer"),
).firstOrNull { it.resolve("settings.gradle.kts").exists() }
if (!superizerFromMaven && superizerDir != null) includeBuild(superizerDir)

dependencyResolutionManagement {
    repositories {
        mavenLocal { mavenContent { includeGroupAndSubgroups("cx.m42.superizer") } }
        // GitHub Packages asks for a token even to read a public package: a PAT with `read:packages`
        // as SuperizerPackagesUsername / SuperizerPackagesPassword in ~/.gradle/gradle.properties, or
        // ORG_GRADLE_PROJECT_* in the environment. Read as optional values so a build that already has
        // the release in mavenLocal does not fail at configuration without the token.
        if (superizerFromMaven || superizerDir == null) {
            fun property(name: String) = providers.gradleProperty(name)
                .orElse(providers.environmentVariable("ORG_GRADLE_PROJECT_$name"))
            maven {
                name = "SuperizerPackages"
                url = uri("https://maven.pkg.github.com/adminization/superizer")
                credentials {
                    username = property("SuperizerPackagesUsername").orNull
                    password = property("SuperizerPackagesPassword").orNull
                }
                mavenContent { includeGroupAndSubgroups("cx.m42.superizer") }
            }
        }
        google {
            mavenContent {
                includeGroupAndSubgroups("androidx")
                includeGroupAndSubgroups("com.android")
                includeGroupAndSubgroups("com.google")
            }
        }
        mavenCentral()
    }
}

// The host: sign-in, the session, push, and the shell every app is drawn in.
include(":composeApp")

// What every app shares: the mobile API client, the string tables, the formatters, and the screens
// of a task and of a run — reachable from the inbox, the board and a project alike.
include(":shared")

// The task and run screens and their blocks (the answer form, the review, the diff, the log): drawn
// from :shared, registered as frames, opened by any app that names them.
include(":screens")

// The apps. Each is one Superizer app: it sees its AppRuntime and :shared, never the host and never
// another app.
include(":apps:inbox")
include(":apps:projects")
include(":apps:runs")
include(":apps:workers")
include(":apps:uploads")
include(":apps:assistant")
