// Corra SDK for Java: shared build conventions.
//
// Modules: bom (corra-sdk-bom), core (corra-core), and one client per Corra product
// (intelligence, datawarehouse, dbaas) generated from the OpenAPI contracts in contracts/ by
// the codegen module. Built with JDK 17, compiled for Java 11 (--release 11), tested on
// Java 11, 17 and 21 (`./gradlew test testJava11 testJava21`).
//
// Publishing: com.vanniktech.maven.publish to Maven Central through the Central Portal (see RELEASING.md).
// The source repository URL lives in ONE place: `corraRepoUrl` in gradle.properties.

import com.vanniktech.maven.publish.MavenPublishBaseExtension

plugins {
    id("com.vanniktech.maven.publish") version "0.37.0" apply false
}

val jacksonVersion = "2.18.2"
val slf4jVersion = "2.0.16"
val junitVersion = "5.11.4"
val wiremockVersion = "3.10.0"
val logbackVersion = "1.5.15"

val publishedModules = mapOf(
    "core" to "corra-core",
    "intelligence" to "intelligence",
    "datawarehouse" to "datawarehouse",
    "dbaas" to "dbaas",
    // Optional add-on (Java 17+): connect agents to the Corra Warehouse MCP with the official MCP Java SDK.
    "mcp" to "corra-mcp",
)

extra["jacksonVersion"] = jacksonVersion
extra["slf4jVersion"] = slf4jVersion

subprojects {
    group = rootProject.group
    version = rootProject.version
    repositories { mavenCentral() }
}

configure(subprojects.filter { it.name in publishedModules.keys }) {
    apply(plugin = "java-library")
    apply(plugin = "com.vanniktech.maven.publish")

    val artifact = publishedModules.getValue(name)

    configure<JavaPluginExtension> {
        // Sources and javadoc jars are added by the publish plugin (configureCorraPublishing).
        toolchain { languageVersion.set(JavaLanguageVersion.of(17)) }
    }

    tasks.withType<JavaCompile>().configureEach {
        options.release.set(11)
        options.encoding = "UTF-8"
        options.compilerArgs.addAll(listOf("-Xlint:all,-serial,-processing", "-parameters"))
    }

    tasks.withType<Javadoc>().configureEach {
        val o = options as StandardJavadocDocletOptions
        o.encoding = "UTF-8"
        o.docTitle = "Corra SDK for Java ${project.version} API"
        o.windowTitle = "Corra SDK for Java ${project.version}"
        o.addStringOption("Xdoclint:all,-missing", "-quiet")
        o.links("https://docs.oracle.com/en/java/javase/11/docs/api/")
        o.source = "11"
        isFailOnError = true
    }

    tasks.withType<Jar>().configureEach {
        manifest {
            attributes(
                "Automatic-Module-Name" to "co.timefiber.corra." + (if (name == "core") "core" else if (project.name == "mcp") "mcp" else "services." + project.name),
                "Implementation-Title" to artifact,
                "Implementation-Version" to project.version,
                "Implementation-Vendor" to "Timefiber Co. Nigeria Limited",
            )
        }
        from(rootProject.file("LICENSE")) { into("META-INF") }
        from(rootProject.file("NOTICE")) { into("META-INF") }
    }

    dependencies {
        "testImplementation"(platform("org.junit:junit-bom:$junitVersion"))
        "testImplementation"("org.junit.jupiter:junit-jupiter")
        "testRuntimeOnly"("org.junit.platform:junit-platform-launcher")
        "testImplementation"("org.wiremock:wiremock-standalone:$wiremockVersion")
        "testImplementation"("ch.qos.logback:logback-classic:$logbackVersion")
        "testImplementation"("com.fasterxml.jackson.dataformat:jackson-dataformat-yaml:$jacksonVersion")
    }

    // testdata/error-names.json: the fixture copy of the canonical exception-name table (sdkregen), compared
    // with the generated code -> class map in each service's tests.
    the<SourceSetContainer>()["test"].resources.srcDir(rootProject.file("testdata"))

    tasks.withType<Test>().configureEach {
        useJUnitPlatform()
        // Service tests read their contract and generated sources (contract-consistency and tenant-neutrality tests).
        systemProperty("corra.contractsDir", rootProject.file("contracts").absolutePath)
        systemProperty("corra.generatedDir", project.layout.buildDirectory.dir("generated/sources/corra/java").get().asFile.absolutePath)
        maxParallelForks = 1
        maxHeapSize = "512m"
        testLogging { events("failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
    }

    // The test matrix: `test` runs on 17; testJava11 / testJava21 run the same tests on 11 and 21.
    val javaToolchains = extensions.getByType<JavaToolchainService>()
    val testSourceSet = the<SourceSetContainer>()["test"]
    for (v in listOf(11, 21)) {
        tasks.register<Test>("testJava$v") {
            description = "Runs the unit tests on Java $v."
            group = "verification"
            testClassesDirs = testSourceSet.output.classesDirs
            classpath = testSourceSet.runtimeClasspath
            javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(v)) })
        }
    }

    configureCorraPublishing(this, artifact)
}

/**
 * Maven Central (Central Portal) publishing, shared by every published module and the BOM.
 *
 * - Credentials: Gradle properties `mavenCentralUsername` / `mavenCentralPassword` (a Central Portal user token;
 *   in CI ORG_GRADLE_PROJECT_mavenCentralUsername / ..Password from the `maven-central` environment secrets).
 * - Signing: in-memory ASCII-armoured key `signingInMemoryKey` + `signingInMemoryKeyPassword`. Without a key
 *   nothing is signed, so local builds and `publishToMavenLocal` work with no secrets.
 * - Release: `publishToMavenCentral` uploads and waits until the deployment is VALIDATED; it is published only when
 *   `mavenCentralAutomaticPublishing=true`, otherwise someone presses "Publish" in the Central Portal.
 * - `./gradlew publishAllPublicationsToLocalRepository` writes build/repo to inspect what would be released.
 */
fun configureCorraPublishing(p: Project, artifact: String) {
    p.extensions.configure<MavenPublishBaseExtension> {
        publishToMavenCentral()
        if (p.findProperty("signingInMemoryKey") != null) signAllPublications()
        coordinates(p.group.toString(), artifact, p.version.toString())
        pom { corraPom(this, artifact) }
    }
    p.extensions.configure<PublishingExtension> {
        repositories {
            maven { name = "local"; url = p.rootProject.layout.buildDirectory.dir("repo").get().asFile.toURI() }
        }
    }
}

extra["configureCorraPublishing"] = { p: Project, artifact: String -> configureCorraPublishing(p, artifact) }

fun corraPom(pom: MavenPom, artifact: String) {
    pom.name.set("Corra SDK for Java - $artifact")
    pom.description.set("Corra SDK for Java: $artifact. Clients for Corra Intelligence, Corra Data Warehouse and Corra DBaaS.")
    pom.url.set("https://corra.timefiber.co/sdk-for-java")
    pom.licenses {
        license {
            name.set("Apache License, Version 2.0")
            url.set("https://www.apache.org/licenses/LICENSE-2.0.txt")
            distribution.set("repo")
        }
    }
    pom.organization {
        name.set("Timefiber Co. Nigeria Limited")
        url.set("https://timefiber.co")
    }
    pom.developers {
        developer {
            id.set("timefiber")
            name.set("Timefiber Co. Nigeria Limited")
            organization.set("Timefiber Co. Nigeria Limited")
            organizationUrl.set("https://timefiber.co")
        }
    }
    // The source repository: corraRepoUrl in gradle.properties (one place to change).
    val repo = (rootProject.findProperty("corraRepoUrl") as String).removeSuffix("/")
    val path = repo.removePrefix("https://")
    pom.scm {
        url.set(repo)
        connection.set("scm:git:$repo.git")
        developerConnection.set("scm:git:ssh://git@$path.git")
        tag.set("v${rootProject.version}")
    }
    pom.issueManagement {
        system.set("GitHub Issues")
        url.set("$repo/issues")
    }
}

// One Javadoc site for every module: the API reference published at
// docs.corra.timefiber.co/sdk-for-java/<version>/api-reference/ (tf-corra-docs scripts/import_reference.sh).
val aggregateJavadoc = tasks.register<Javadoc>("aggregateJavadoc") {
    description = "Generates the API reference of every published module in build/docs/javadoc-all."
    group = "documentation"
    val libs = subprojects.filter { it.name in publishedModules.keys }
    libs.forEach { p -> dependsOn(p.tasks.named("compileJava")) }
    source(libs.map { p -> p.the<SourceSetContainer>()["main"].allJava })
    classpath = files(libs.map { p -> p.the<SourceSetContainer>()["main"].compileClasspath + p.the<SourceSetContainer>()["main"].output })
    setDestinationDir(layout.buildDirectory.dir("docs/javadoc-all").get().asFile)
    javadocTool.set(project(":core").extensions.getByType<JavaToolchainService>().javadocToolFor { languageVersion.set(JavaLanguageVersion.of(17)) })
    val o = options as StandardJavadocDocletOptions
    o.encoding = "UTF-8"
    o.docTitle = "Corra SDK for Java ${project.version} API"
    o.windowTitle = "Corra SDK for Java ${project.version}"
    o.addStringOption("Xdoclint:all,-missing", "-quiet")
    o.links("https://docs.oracle.com/en/java/javase/11/docs/api/")
    // corra-mcp is compiled for Java 17 (the MCP Java SDK's baseline); the rest of the API is Java 11.
    o.source = "17"
    o.group("Core", "co.timefiber.corra.core*")
    o.group("Corra Intelligence", "co.timefiber.corra.services.intelligence*")
    o.group("Corra Data Warehouse", "co.timefiber.corra.services.datawarehouse*")
    o.group("Corra DBaaS", "co.timefiber.corra.services.dbaas*")
    o.group("MCP (Corra Warehouse MCP, Corra Capabilities MCP)", "co.timefiber.corra.mcp*")
    o.bottom = "Copyright 2026 Timefiber Co. Nigeria Limited. Corra SDK for Java, Apache License 2.0."
}
