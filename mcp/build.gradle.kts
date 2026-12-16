// corra-mcp: an optional add-on that connects agents to Corra's MCP servers with the official MCP Java SDK
// (io.modelcontextprotocol.sdk). Warehouse MCP: OAuth client credentials (private_key_jwt or mTLS), discovery,
// token cache, the transport's authorization hooks and a typed client. Capabilities MCP: URL and discovery helpers.
//
// The MCP Java SDK needs Java 17, so this module is compiled for 17 (the other artifacts stay on 11) and its tests
// run on 17 and 21 only. WarehouseMcpTools is generated at build time from the copied catalogue in contracts/.
val generated = layout.buildDirectory.dir("generated/sources/corra/java")
val contract = rootProject.file("contracts/corra-warehouse-mcp-tools-2026-12-16.json")
val mcpVersion = "2.2.1"

val codegen = configurations.create("codegen")
val toolchains = project.extensions.getByType<JavaToolchainService>()

dependencies {
    "api"(project(":core"))
    "api"("io.modelcontextprotocol.sdk:mcp-core:$mcpVersion")
    // The MCP SDK's JSON binding on Jackson 2 (the line corra-core uses).
    "api"("io.modelcontextprotocol.sdk:mcp-json-jackson2:$mcpVersion")
    codegen(project(":codegen"))
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(17)
}

tasks.withType<Javadoc>().configureEach {
    val o = options as StandardJavadocDocletOptions
    o.source = "17"
}

// The MCP Java SDK does not run on Java 11.
tasks.named("testJava11") { enabled = false }

val generateMcpTools = tasks.register<JavaExec>("generateMcpTools") {
    description = "Generates WarehouseMcpTools from the Warehouse MCP catalogue."
    classpath = codegen
    mainClass.set("co.timefiber.corra.codegen.McpToolsGenerator")
    args(contract.absolutePath, generated.get().asFile.absolutePath)
    inputs.file(contract)
    inputs.files(codegen)
    outputs.dir(generated)
    javaLauncher.set(toolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(17)) })
    maxHeapSize = "256m"
}

the<SourceSetContainer>()["main"].java.srcDir(generateMcpTools)

dependencies {
    "testImplementation"(testFixtures(project(":core")))
}
