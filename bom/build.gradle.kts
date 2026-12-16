// corra-sdk-bom: import it once, then add the Corra clients you use without versions.
// Published with the same Maven Central settings as the libraries (configureCorraPublishing in the root build).
plugins {
    `java-platform`
}
apply(plugin = "com.vanniktech.maven.publish")

dependencies {
    constraints {
        api(project(":core"))
        api(project(":intelligence"))
        api(project(":datawarehouse"))
        api(project(":dbaas"))
        api(project(":mcp"))
    }
}

@Suppress("UNCHECKED_CAST")
(rootProject.extra["configureCorraPublishing"] as (Project, String) -> Unit)(project, "corra-sdk-bom")
