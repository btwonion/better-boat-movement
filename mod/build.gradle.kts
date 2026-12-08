@file:Suppress("SpellCheckingInspection", "UnstableApiUsage")

import me.modmuss50.mpp.platforms.modrinth.ModrinthEnvironment
import net.fabricmc.loom.api.LoomGradleExtensionAPI
import net.neoforged.moddevgradle.dsl.ModDevExtension

plugins {
    alias(libs.plugins.kotlin)
    alias(libs.plugins.kotlinx.serialization)

    alias(libs.plugins.mtk.propapply)
    alias(libs.plugins.mtk.commonconf)

    alias(libs.plugins.mod.publish)

    `maven-publish`
}

val isFabric = property("modstitch.platform") == "fabric-loom"
val loader = if (isFabric) "fabric" else "neoforge"

val beta: Int = property("mod.beta").toString().toInt()
val majorVersion: String = property("mod.major-version").toString()
val mcVersion = property("vers.mcVersion").toString()
version = "$majorVersion${if (beta != 0) "-beta$beta" else ""}-$mcVersion+$loader" // Pattern is '1.0.0-beta1-1.20.6-pre.2+fabric'
group = property("mod.group").toString()

val flk: String = "${libs.versions.fabric.language.kotlin.get()}${libs.versions.kotlin.get()}"
val fabricLoader = libs.versions.fabric.loader.get()
commonconf {
    minecraftVersion = mcVersion
    loaderVersion = if (isFabric) fabricLoader else property("vers.deps.fml").toString()
}

if (isFabric) extensions.configure<LoomGradleExtensionAPI> {
    runConfigs.all { generateRunConfig.set(false) }
} else extensions.configure<ModDevExtension> {
    runs.register("client") { client() }
    mods.register("main") { sourceSet(sourceSets.main.get()) }
}

kotlin {
    jvmToolchain(25)
}

java {
    withSourcesJar()
}

base {
    archivesName = rootProject.name
}

stonecutter {
    constants.match(loader, "fabric", "neoforge")
}

repositories {
    mavenCentral()
    maven("https://maven.terraformersmc.com")
    maven("https://repo.nyon.dev/releases")
    maven("https://maven.isxander.dev/releases")
}

dependencies {
    fun propDependency(id: String, configuration: String = "implementation", artifact: (String) -> String) {
        findProperty("vers.deps.$id")?.let { configuration(artifact(it.toString())) }
    }

    if (isFabric) {
        propDependency("fapi", "api") { "net.fabricmc.fabric-api:fabric-api:$it" }
        implementation("net.fabricmc:fabric-language-kotlin:$flk")
        propDependency("modMenu") { "com.terraformersmc:modmenu:$it" }
    } else {
        propDependency("klf", "api") { "dev.nyon:KotlinLangForge:${libs.versions.klf.get()}-k${libs.versions.kotlin.get()}-$it+neoforge" }
    }

    propDependency("yacl") { "dev.isxander:yet-another-config-lib:$it" }

    api(libs.konfig)
    ccJarInJar(libs.konfig)
}

tasks {
    processResources {
        val properties = mapOf(
            "mod_id" to "mod.id",
            "mod_name" to "mod.name",
            "mod_description" to "mod.description",
            "repo" to "mod.repo",
            "icon" to "mod.icon",
            "mc" to "vers.mcVersionRange",
            "fapi" to "vers.deps.fapi",
            "yacl" to "vers.deps.yacl",
            "modmenu" to "vers.deps.modMenu"
        ).mapValues { (_, key) -> findProperty(key)?.toString().orEmpty() } + mapOf(
            "mod_version" to project.version.toString(),
            "fabric_loader" to fabricLoader,
            "flk" to flk
        )

        inputs.properties(properties)
        exclude(if (isFabric) "META-INF/neoforge.mods.toml" else "fabric.mod.json")
        filesMatching(listOf("fabric.mod.json", "META-INF/neoforge.mods.toml")) { expand(properties) }
    }

    register("releaseMod") {
        description = "Release mod to GitHub, Modrinth, CurseForge and Maven"
        group = "publishing"

        dependsOn("publishMods")
        dependsOn("publish")
    }
}

val changelogText = buildString {
    append("# v${project.version}\n")
    if (beta != 0) appendLine("### As this is still a beta version, this version can contain bugs. Feel free to report ANY misbehaviours and errors!")
    rootDir.resolve("changelog.md").readText().also(::append)
}

val supportedMcVersions: List<String> =
    property("vers.supportedMcVersions").toString().split(',').map(String::trim).filter(String::isNotEmpty)

publishMods {
    displayName = "v${project.version}"
    file = tasks.jar.flatMap { it.archiveFile }
    changelog = changelogText
    type = if (beta != 0) BETA else STABLE
    if (isFabric) modLoaders.addAll("fabric", "quilt") else modLoaders.add("neoforge")

    modrinth {
        projectId = "wTfH1dkt"
        accessToken = providers.environmentVariable("MODRINTH_API_KEY")
        minecraftVersions.addAll(supportedMcVersions)
        environment = ModrinthEnvironment.CLIENT_AND_SERVER

        if (isFabric) {
            requires { slug = "fabric-api" }
            requires { slug = "fabric-language-kotlin" }
            optional { slug = "modmenu" }
        } else {
            requires { slug = "kotlin-lang-forge" }
        }

        requires { slug = "yacl" }
    }

    curseforge {
        projectId = "1244671"
        accessToken = providers.environmentVariable("CURSEFORGE_API_KEY")
        minecraftVersions.addAll(supportedMcVersions.filterNot { '-' in it })
        client = true
        server = true

        if (isFabric) {
            requires { slug = "fabric-api" }
            requires { slug = "fabric-language-kotlin" }
            optional { slug = "modmenu" }
        } else {
            requires { slug = "kotlinlangforge" }
        }

        requires { slug = "yacl" }
    }

    github {
        repository = property("mod.repo").toString()
        accessToken = providers.environmentVariable("GITHUB_TOKEN")
        commitish = property("mod.main-branch").toString()
    }
}

publishing {
    repositories {
        maven {
            name = "nyon"
            url = uri("https://repo.nyon.dev/releases")
            credentials {
                username = providers.environmentVariable("NYON_USERNAME").orNull
                password = providers.environmentVariable("NYON_PASSWORD").orNull
            }
        }
    }
    publications {
        create<MavenPublication>("maven") {
            artifactId = property("mod.name").toString()
            from(components["java"])
        }
    }
}
