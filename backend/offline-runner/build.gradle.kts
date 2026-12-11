plugins {
    application
}

description = "Self-contained offline round-only solver CLI"

dependencies {
    implementation(project(":backend:domain"))
    implementation(project(":backend:application"))
    implementation(project(":backend:scheduling-engine"))
    implementation("com.fasterxml.jackson.core:jackson-databind")
}

application {
    applicationName = "framesync-offline"
    mainClass.set("com.framesync.offline.OfflineRunner")
    applicationDefaultJvmArgs = listOf("--enable-native-access=ALL-UNNAMED")
}

tasks.named<Test>("test") {
    dependsOn(tasks.named("installDist"))
    testLogging {
        showStandardStreams = true
    }
    systemProperty(
        "framesync.offline.distribution",
        layout.buildDirectory.dir("install/framesync-offline").get().asFile.absolutePath,
    )
    systemProperty("framesync.offline.project", rootProject.projectDir.absolutePath)
}
