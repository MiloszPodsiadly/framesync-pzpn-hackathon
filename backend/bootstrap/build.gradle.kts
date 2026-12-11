plugins {
    application
    alias(libs.plugins.spring.boot)
}

description = "FrameSync Spring Boot entry point"

dependencies {
    implementation(project(":backend:domain"))
    implementation(project(":backend:application"))
    implementation(project(":backend:scheduling-engine"))
    implementation(project(":backend:infrastructure"))
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    runtimeOnly("org.postgresql:postgresql:${libs.versions.postgresql.get()}")
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.boot:spring-boot-resttestclient")
    testImplementation("org.testcontainers:testcontainers-postgresql:${libs.versions.testcontainers.get()}")
}

application {
    mainClass.set("com.framesync.bootstrap.FrameSyncApplication")
}

tasks.bootJar {
    archiveFileName.set("framesync-bootstrap.jar")
}

tasks.jar {
    enabled = false
}

tasks.withType<Test>().configureEach {
    systemProperty("framesync.openapi.contract", rootProject.file("docs/api/openapi.yaml").absolutePath)
}
