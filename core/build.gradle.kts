// corra-core: credentials, token exchange, HTTP, retries, errors, paginators, waiters, logging.
val jacksonVersion = rootProject.extra["jacksonVersion"] as String
val slf4jVersion = rootProject.extra["slf4jVersion"] as String

dependencies {
    "api"("com.fasterxml.jackson.core:jackson-databind:$jacksonVersion")
    "api"("com.fasterxml.jackson.datatype:jackson-datatype-jsr310:$jacksonVersion")
    "api"("org.slf4j:slf4j-api:$slf4jVersion")
}

// The SDK version, for the user agent.
val versionResource = tasks.register("versionResource") {
    val out = layout.buildDirectory.dir("generated/resources/version")
    val v = project.version.toString()
    inputs.property("version", v)
    outputs.dir(out)
    doLast {
        val f = out.get().file("co/timefiber/corra/core/internal/version.properties").asFile
        f.parentFile.mkdirs()
        f.writeText("version=$v\n")
    }
}
the<SourceSetContainer>()["main"].resources.srcDir(versionResource)

// Shared test helpers for the service modules (conformance checks against error-names.json and the contracts).
apply(plugin = "java-test-fixtures")
dependencies {
    "testFixturesImplementation"(platform("org.junit:junit-bom:5.11.4"))
    "testFixturesImplementation"("org.junit.jupiter:junit-jupiter-api")
    "testFixturesImplementation"("com.fasterxml.jackson.dataformat:jackson-dataformat-yaml:$jacksonVersion")
}
// Test fixtures are not published.
val javaComponent = components["java"] as AdhocComponentWithVariants
javaComponent.withVariantsFromConfiguration(configurations["testFixturesApiElements"]) { skip() }
javaComponent.withVariantsFromConfiguration(configurations["testFixturesRuntimeElements"]) { skip() }
// The publish plugin adds a sources variant for every feature, test fixtures included: skip that one too.
afterEvaluate {
    configurations.findByName("testFixturesSourcesElements")?.let { javaComponent.withVariantsFromConfiguration(it) { skip() } }
}
