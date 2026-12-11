description = "CP-SAT scheduling engine"

dependencies {
    api(project(":backend:domain"))
    api(project(":backend:application"))
    implementation("com.google.ortools:ortools-java:${libs.versions.ortools.get()}")
    testImplementation(testFixtures(project(":backend:domain")))
}
