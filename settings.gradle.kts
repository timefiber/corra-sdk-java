plugins {
    // Downloads the JDKs the test matrix needs (11, 17, 21) when they are not installed.
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "corra-sdk-java"

include("codegen", "bom", "core", "intelligence", "datawarehouse", "dbaas", "mcp")
project(":intelligence").projectDir = file("services/intelligence")
project(":datawarehouse").projectDir = file("services/datawarehouse")
project(":dbaas").projectDir = file("services/dbaas")
