description = "JDBC and Flyway adapters"

dependencies {
    api(project(":backend:domain"))
    api(project(":backend:application"))
    implementation("org.springframework.boot:spring-boot-starter-jdbc")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    implementation("org.flywaydb:flyway-core:${libs.versions.flyway.get()}")
    runtimeOnly("org.flywaydb:flyway-database-postgresql:${libs.versions.flyway.get()}")
    runtimeOnly("org.postgresql:postgresql:${libs.versions.postgresql.get()}")
    testImplementation(project(":backend:scheduling-engine"))
    testImplementation("org.testcontainers:testcontainers-postgresql:${libs.versions.testcontainers.get()}")
}
