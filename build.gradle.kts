import com.diffplug.gradle.spotless.SpotlessExtension
import org.gradle.api.JavaVersion
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.api.tasks.testing.Test
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.jvm.toolchain.JavaLanguageVersion
import org.gradle.api.plugins.JavaPluginExtension

plugins {
    alias(libs.plugins.spring.boot) apply false
    alias(libs.plugins.spotless) apply false
}

group = "com.framesync"
version = "0.1.0"

val springBootVersion = libs.versions.spring.boot.get()
val googleJavaFormatVersion = libs.versions.google.java.format.get()

if (JavaVersion.current() != JavaVersion.VERSION_25) {
    throw GradleException("FrameSync builds must run on Java 25; current Gradle JVM is ${JavaVersion.current()}.")
}

subprojects {
    if (path.startsWith(":backend:")) {
        apply(plugin = "java-library")
        apply(plugin = "com.diffplug.spotless")

        extensions.configure<JavaPluginExtension> {
            toolchain.languageVersion.set(JavaLanguageVersion.of(25))
        }

        dependencies {
            add("implementation", platform("org.springframework.boot:spring-boot-dependencies:$springBootVersion"))
            add("testImplementation", platform("org.springframework.boot:spring-boot-dependencies:$springBootVersion"))
            add("testImplementation", "org.junit.jupiter:junit-jupiter")
            add("testImplementation", "org.assertj:assertj-core")
            add("testRuntimeOnly", "org.junit.platform:junit-platform-launcher")
        }

        dependencyLocking {
            lockAllConfigurations()
        }

        extensions.configure<SpotlessExtension> {
            java {
                target("src/**/*.java")
                googleJavaFormat(googleJavaFormatVersion)
            }
        }

        tasks.withType<JavaCompile>().configureEach {
            options.release.set(25)
            options.encoding = "UTF-8"
            options.compilerArgs.add("-Xlint:all")
        }

        tasks.withType<Test>().configureEach {
            useJUnitPlatform()
            maxParallelForks = 1
            jvmArgs("--enable-native-access=ALL-UNNAMED")
        }
    }
}

val architectureRules = mapOf(
    ":backend:domain" to setOf(
        "org.springframework",
        "org.flywaydb",
        "org.postgresql",
        "com.google.ortools",
        "java.sql",
        "javax.sql",
        "jakarta.persistence",
        "com.framesync.bootstrap.api",
    ),
    ":backend:application" to setOf(
        "org.springframework",
        "org.flywaydb",
        "org.postgresql",
        "com.google.ortools",
        "java.sql",
        "javax.sql",
        "jakarta.persistence",
        "com.framesync.bootstrap.api",
    ),
    ":backend:scheduling-engine" to setOf(
        "org.springframework",
        "org.flywaydb",
        "org.postgresql",
        "java.sql",
        "javax.sql",
        "jakarta.persistence",
        "com.framesync.bootstrap.api",
    ),
    ":backend:offline-runner" to setOf(
        "org.springframework",
        "org.flywaydb",
        "org.postgresql",
        "java.sql",
        "javax.sql",
        "jakarta.persistence",
        "com.framesync.bootstrap.api",
    ),
)

val forbiddenArtifactGroups = mapOf(
    ":backend:domain" to setOf("org.springframework", "org.flywaydb", "org.postgresql", "com.google.ortools"),
    ":backend:application" to setOf("org.springframework", "org.flywaydb", "org.postgresql", "com.google.ortools"),
    ":backend:scheduling-engine" to setOf("org.springframework", "org.flywaydb", "org.postgresql"),
    ":backend:offline-runner" to setOf("org.springframework", "org.flywaydb", "org.postgresql"),
)

val architectureSourceFiles = architectureRules.keys.flatMap { path ->
    project(path).fileTree("src/main/java") { include("**/*.java") }.files
}

tasks.register("verifyArchitectureBoundaries") {
    group = "verification"
    description = "Checks framework, persistence, HTTP, and solver dependency boundaries."
    inputs.files(architectureSourceFiles)

    doLast {
        val violations = mutableListOf<String>()
        val importPattern = Regex("^\\s*import\\s+(?:static\\s+)?([\\w$.*]+)\\s*;")

        architectureRules.forEach { (path, forbiddenPackages) ->
            val module = project(path)
            val sourceFiles = module.fileTree("src/main/java") { include("**/*.java") }.files
            sourceFiles.forEach { sourceFile ->
                sourceFile.readLines().forEachIndexed { index, line ->
                    val importedType = importPattern.find(line)?.groupValues?.get(1) ?: return@forEachIndexed
                    if (forbiddenPackages.any { importedType == it || importedType.startsWith("$it.") }) {
                        violations += "$path/${sourceFile.relativeTo(module.projectDir).invariantSeparatorsPath}:${index + 1} imports forbidden package $importedType"
                    }
                }
            }

            val forbiddenGroups = forbiddenArtifactGroups.getValue(path)
            listOf("compileClasspath", "runtimeClasspath").forEach { configurationName ->
                val classpathArtifacts = module.configurations.getByName(configurationName)
                    .incoming.artifacts.artifacts
                classpathArtifacts.forEach { artifact ->
                    val componentId = artifact.id.componentIdentifier
                    if (componentId is ModuleComponentIdentifier &&
                        forbiddenGroups.any { componentId.group == it || componentId.group.startsWith("$it.") }
                    ) {
                        violations += "$path $configurationName contains forbidden dependency ${componentId.displayName}"
                    }
                }
            }
        }

        if (violations.isNotEmpty()) {
            throw GradleException("Architecture boundary violations:\n${violations.joinToString("\n")}")
        }
        logger.lifecycle("Architecture boundaries verified for ${architectureRules.keys.joinToString()}")
    }
}
