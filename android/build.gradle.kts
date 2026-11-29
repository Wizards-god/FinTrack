// The plugins every module picks from. Versions live in gradle/libs.versions.toml.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
}

/*
 * ktlint, the Kotlin style check, run as plain Gradle tasks (no plugin), with its version in
 * gradle/libs.versions.toml so Dependabot keeps it up to date. The rules are in .editorconfig.
 *   gradlew ktlintCheck   lists any style problems and fails if there are some (GitHub runs it on every push)
 *   gradlew ktlintFormat  fixes the ones it can by itself
 */
// Made with create() rather than "by configurations.creating", which Gradle 10 removes.
val ktlint: Configuration = configurations.create("ktlint")

dependencies {
    ktlint(libs.ktlint.cli) {
        attributes {
            attribute(Bundling.BUNDLING_ATTRIBUTE, objects.named(Bundling.EXTERNAL))
        }
    }
}

val ktlintFiles = listOf("**/src/**/*.kt", "**/*.kts", "!**/build/**")

tasks.register<JavaExec>("ktlintCheck") {
    group = LifecycleBasePlugin.VERIFICATION_GROUP
    description = "Checks the Kotlin code style with ktlint."
    classpath = ktlint
    mainClass.set("com.pinterest.ktlint.Main")
    args = listOf("--relative") + ktlintFiles
}

tasks.register<JavaExec>("ktlintFormat") {
    group = LifecycleBasePlugin.VERIFICATION_GROUP
    description = "Fixes the Kotlin code style problems ktlint can fix by itself."
    classpath = ktlint
    mainClass.set("com.pinterest.ktlint.Main")
    // ktlint's own instructions for running it from Gradle on Java 16 and later ask for this.
    jvmArgs("--add-opens=java.base/java.lang=ALL-UNNAMED")
    args = listOf("--relative", "--format") + ktlintFiles
}
