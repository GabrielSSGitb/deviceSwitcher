plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    application
}

dependencies {
    implementation(project(":core:model"))
    implementation(libs.kotlinx.serialization.json)
    testImplementation(libs.junit)
}

application {
    mainClass.set("br.edu.deviceswitcher.agent.AgentMainKt")
}

tasks.register<Jar>("fatJar") {
    group = "distribution"
    description = "Gera o agente desktop como JAR executavel (java -jar device-switcher-agent.jar)."
    archiveFileName.set("device-switcher-agent.jar")
    manifest { attributes["Main-Class"] = "br.edu.deviceswitcher.agent.AgentMainKt" }
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    from(sourceSets.main.get().output)
    dependsOn(configurations.runtimeClasspath)
    from({
        configurations.runtimeClasspath.get()
            .filter { it.name.endsWith("jar") }
            .map { zipTree(it) }
    })
    exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "META-INF/versions/**/module-info.class")
}
