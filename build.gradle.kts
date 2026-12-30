plugins {
    alias(libs.plugins.fabric.loom)
    alias(libs.plugins.kotlin.jvm)
}

val archivesBaseName = providers.gradleProperty("archives_base_name").get()
val mavenGroup = providers.gradleProperty("maven_group").get()

base {
    archivesName = archivesBaseName
    version = libs.versions.mod.version.get()
    group = mavenGroup
}

repositories {
    maven {
        name = "meteor-maven"
        url = uri("https://maven.meteordev.org/releases")
    }
    maven {
        name = "meteor-maven-snapshots"
        url = uri("https://maven.meteordev.org/snapshots")
    }
}

// one jar for all supported versions. ./gradlew runClient -Pmc=26.4.1 to try another one
val mc = providers.gradleProperty("mc").getOrElse(libs.versions.minecraft.get())

dependencies {
    minecraft("com.mojang:minecraft:$mc")
    implementation(libs.fabric.loader)
    implementation(libs.fabric.kotlin)
    implementation("meteordevelopment:meteor-client:$mc-SNAPSHOT")
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(libs.versions.jdk.get().toInt()))
    }
}

tasks {
    processResources {
        val modVersion = project.version
        inputs.property("version", modVersion)
        filesMatching("fabric.mod.json") {
            expand("version" to modVersion)
        }
    }

    jar {
        inputs.property("archivesName", archivesBaseName)
        val licenseName = "LICENSE_$archivesBaseName"

        from("LICENSE") {
            rename("LICENSE", licenseName)
        }
    }
}
