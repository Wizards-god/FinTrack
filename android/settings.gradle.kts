// FinTrack for Android: the native app that sits next to the website in ../public.
//
// Two modules:
//   :core  plain Kotlin, no Android. The database records and all the money logic, ported from
//          public/js/data and public/js/finance. It has fast unit tests that check its numbers
//          against the website's own code.
//   :app   the Android app itself: Jetpack Compose screens styled for Samsung's One UI.

pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "FinTrack"
include(":app", ":core")
