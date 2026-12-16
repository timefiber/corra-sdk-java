// datawarehouse: the Corra client generated from contracts/corra-datawarehouse-2026-12-16.yaml, plus hand-written
// customisations in src/main/java (waiters, FileDropTransferManager).
val generated = layout.buildDirectory.dir("generated/sources/corra/java")
val errorNames = rootProject.file("contracts/error-names.json")
val contract = rootProject.file("contracts/corra-datawarehouse-2026-12-16.yaml")

val codegen = configurations.create("codegen")
val toolchains = project.extensions.getByType<JavaToolchainService>()

dependencies {
    "api"(project(":core"))
    codegen(project(":codegen"))
}

val generateClient = tasks.register<JavaExec>("generateClient") {
    description = "Generates the DataWarehouse client from its OpenAPI contract."
    classpath = codegen
    mainClass.set("co.timefiber.corra.codegen.Generator")
    args(contract.absolutePath, generated.get().asFile.absolutePath, "datawarehouse", "DataWarehouse", errorNames.absolutePath)
    inputs.file(contract)
    inputs.file(errorNames)
    inputs.files(codegen)
    outputs.dir(generated)
    javaLauncher.set(toolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(17)) })
    maxHeapSize = "512m"
}

the<SourceSetContainer>()["main"].java.srcDir(generateClient)

dependencies {
    // The developer guide's samples (src/test/java/co/timefiber/corra/examples) also use the other clients.
    "testImplementation"(project(":intelligence"))
    "testImplementation"(project(":dbaas"))
}

// The samples read and write exports/... relative to the working directory: keep it inside build/.
tasks.withType<Test>().configureEach {
    val dir = layout.buildDirectory.dir("test-work").get().asFile
    workingDir = dir
    doFirst { dir.mkdirs() }
}

dependencies {
    "testImplementation"(testFixtures(project(":core")))
}
