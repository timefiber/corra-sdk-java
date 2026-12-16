// The Corra SDK code generator: OpenAPI 3.1 contract -> client, models, paginators, exceptions.
// Build-time only; not published.
plugins { java }

val jacksonVersion = rootProject.extra["jacksonVersion"] as String

java { toolchain { languageVersion.set(JavaLanguageVersion.of(17)) } }
tasks.withType<JavaCompile>().configureEach { options.release.set(11); options.encoding = "UTF-8" }

dependencies {
    implementation("com.fasterxml.jackson.core:jackson-databind:$jacksonVersion")
    implementation("com.fasterxml.jackson.dataformat:jackson-dataformat-yaml:$jacksonVersion")
}
