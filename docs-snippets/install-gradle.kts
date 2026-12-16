dependencies {
    implementation(platform("{{ sdk.group_id }}:corra-sdk-bom:{{ sdk.current_version }}"))
    // Add the clients you use; versions come from the BOM.
    implementation("{{ sdk.group_id }}:datawarehouse")
    implementation("{{ sdk.group_id }}:intelligence")
    implementation("{{ sdk.group_id }}:dbaas")
    // The SDK logs through SLF4J: add a binding such as Logback.
    runtimeOnly("ch.qos.logback:logback-classic:1.5.15")
}
