import java.util.Properties

plugins {
    id("java")
    id("org.jetbrains.kotlin.jvm") version "2.4.20"
    id("org.jetbrains.intellij.platform") version "2.19.0"
    id("org.jlleitschuh.gradle.ktlint") version "14.2.0"
}

group = providers.gradleProperty("pluginGroup").get()
version = providers.gradleProperty("pluginVersion").get()

/** Machine-local defaults (gitignored); see https://plugins.jetbrains.com/docs/intellij/plugin-signing.html */
val localProperties =
    Properties().apply {
        val f = rootProject.file("local.properties")
        if (f.isFile) f.inputStream().use(::load)
    }

fun signingCertificateChainFile(): String? =
    System.getenv("PLUGIN_SIGNING_CERT_CHAIN_FILE")
        ?: localProperties.getProperty("pluginSigning.certificateChainFile")
        ?: findProperty("pluginSigning.certificateChainFile") as String?

fun signingPrivateKeyFile(): String? =
    System.getenv("PLUGIN_SIGNING_PRIVATE_KEY_FILE")
        ?: localProperties.getProperty("pluginSigning.privateKeyFile")
        ?: findProperty("pluginSigning.privateKeyFile") as String?

fun signingPrivateKeyPassword(): String? =
    System.getenv("PLUGIN_SIGNING_PRIVATE_KEY_PASSWORD")
        ?: localProperties.getProperty("pluginSigning.privateKeyPassword")
        ?: findProperty("pluginSigning.privateKeyPassword") as String?

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

dependencies {
    intellijPlatform {
        intellijIdea(providers.gradleProperty("platformVersion"))
    }
    testImplementation("org.junit.jupiter:junit-jupiter:6.1.3")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
}

// The Claude mod ships its hooks only: its tests and the types Claude Code generates stay out.
tasks.processResources {
    exclude("claude-mod/*/tests/**", "claude-mod/*/.claude-plugin/types/**", "claude-mod/*/tsconfig.json")
}

tasks.named("buildPlugin") {
    dependsOn(tasks.test)
}

// Build with JDK 25, but emit Java 17 bytecode so the plugin still loads on every supported IDE runtime.
kotlin {
    jvmToolchain(25)
    compilerOptions {
        // Emit real JVM default methods instead of DefaultImpls bridges. Without this, Kotlin
        // generates synthetic references to every default method on implemented platform
        // interfaces (e.g. ToolWindowFactory.getAnchor/getIcon/manage), which the Marketplace
        // verifier flags as experimental/deprecated API usage the plugin never actually calls.
        freeCompilerArgs.add("-jvm-default=no-compatibility")
    }
}

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(17)
}

intellijPlatform {
    buildSearchableOptions = false

    pluginConfiguration {
        name = providers.gradleProperty("pluginName")
        version = providers.gradleProperty("pluginVersion")
        ideaVersion {
            sinceBuild = providers.gradleProperty("pluginSinceBuild")
            untilBuild = providers.gradleProperty("pluginUntilBuild")
        }
    }

    signing {
        val chain = signingCertificateChainFile()
        val key = signingPrivateKeyFile()
        if (chain != null && key != null) {
            certificateChainFile.set(file(chain))
            privateKeyFile.set(file(key))
            signingPrivateKeyPassword()?.let { password.set(it) }
        }
    }

    publishing {
        token = System.getenv("PUBLISH_TOKEN")
        // Route by version suffix: "1.0.0" -> default (stable); "1.1.0-eap.2" -> "eap"; "1.1.0-beta" -> "beta".
        val versionValue = providers.gradleProperty("pluginVersion").get()
        val channel = versionValue.substringAfter('-', "").substringBefore('.').ifEmpty { "default" }
        channels = listOf(channel)
    }
}
