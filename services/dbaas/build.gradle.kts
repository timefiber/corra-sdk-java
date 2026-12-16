// dbaas: the Corra client generated from contracts/corra-dbaas-2026-12-16.yaml, plus hand-written
// customisations in src/main/java (sealed credential delivery). Its waiters are generated from x-corra-waiters.
val generated = layout.buildDirectory.dir("generated/sources/corra/java")
val errorNames = rootProject.file("contracts/error-names.json")
val contract = rootProject.file("contracts/corra-dbaas-2026-12-16.yaml")

val codegen = configurations.create("codegen")
val toolchains = project.extensions.getByType<JavaToolchainService>()

dependencies {
    "api"(project(":core"))
    codegen(project(":codegen"))
}

val generateClient = tasks.register<JavaExec>("generateClient") {
    description = "Generates the Dbaas client from its OpenAPI contract."
    classpath = codegen
    mainClass.set("co.timefiber.corra.codegen.Generator")
    args(contract.absolutePath, generated.get().asFile.absolutePath, "dbaas", "Dbaas", errorNames.absolutePath)
    inputs.file(contract)
    inputs.file(errorNames)
    inputs.files(codegen)
    outputs.dir(generated)
    javaLauncher.set(toolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(17)) })
    maxHeapSize = "512m"
}

the<SourceSetContainer>()["main"].java.srcDir(generateClient)

dependencies {
    "testImplementation"(testFixtures(project(":core")))
}
