@file:Suppress("SpellCheckingInspection", "UnstableApiUsage", "RedundantNullableReturnType")

import me.modmuss50.mpp.platforms.modrinth.ModrinthEnvironment
import net.fabricmc.loom.api.LoomGradleExtensionAPI
import net.neoforged.moddevgradle.dsl.ModDevExtension
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    `java-library`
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
    runs.register("mainClient") {
        client()
        sourceSet = sourceSets.main
        gameDirectory = layout.projectDirectory.dir("run")
        environment("WAYLAND_DISPLAY", "")
        environment("XDG_SESSION_TYPE", "x11")
    }
    mods.register("main") { sourceSet(sourceSets.main.get()) }
}

java {
    sourceCompatibility = JavaVersion.VERSION_25
    targetCompatibility = JavaVersion.VERSION_25
    withSourcesJar()
}

base {
    archivesName.set(rootProject.name)
}

stonecutter {
    listOf("neoforge", "fabric").map { it to (loader == it) }
        .forEach { (name, isCurrent) -> constants[name] = isCurrent }
}

repositories {
    mavenCentral()
    maven("https://maven.terraformersmc.com")
    maven("https://repo.nyon.dev/releases")
    maven("https://maven.isxander.dev/releases")
    maven("https://maven.neoforged.net/releases/")
    maven("https://api.modrinth.com/maven")
}

dependencies {
    fun propDependency(id: String, configuration: String = "implementation", artifact: (String) -> String) {
        prop("vers.deps.$id") { configuration(artifact(it)) }
    }

    if (isFabric) {
        propDependency("fapi", "api") { "net.fabricmc.fabric-api:fabric-api:$it" }
        implementation("net.fabricmc:fabric-language-kotlin:$flk")
        propDependency("modMenu") { "com.terraformersmc:modmenu:$it" }
    } else {
        propDependency("klf", "api") { "dev.nyon:KotlinLangForge:2.11.2-k${libs.versions.kotlin.get()}-$it+neoforge" }
    }

    propDependency("yacl") { "dev.isxander:yet-another-config-lib:$it" }

    api(libs.konfig)
    ccJarInJar(libs.konfig)
}

tasks {
    processResources {
        val manifest = if (isFabric) "fabric.mod.json" else "META-INF/neoforge.mods.toml"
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
        ).mapValues { (_, key) -> prop(key) { it }.orEmpty() } + mapOf(
            "mod_version" to project.version.toString(),
            "mod_license" to "GNU General Public License v3.0",
            "mod_author" to "btwonion",
            "fabric_loader" to fabricLoader,
            "flk" to flk
        )

        inputs.properties(properties)
        from(rootProject.file("mod/src/main/templates")) {
            include(manifest)
            expand(properties)
        }
    }

    register("releaseMod") {
        description = "Release mod to GitHub, Modrinth, CurseForge and Maven"
        group = "publishing"

        dependsOn("publishMods")
        dependsOn("publish")
    }

    withType<KotlinCompile> {
        compilerOptions {
            jvmTarget = JvmTarget.JVM_25
        }

        dependsOn("stonecutterGenerate")
    }
}

val changelogText = buildString {
    append("# v${project.version}\n")
    if (beta != 0) appendLine("### As this is still a beta version, this version can contain bugs. Feel free to report ANY misbehaviours and errors!")
    rootDir.resolve("changelog.md").readText().also(::append)
}

val supportedMcVersions: List<String> =
    property("vers.supportedMcVersions")!!.toString().split(',').map(String::trim).filter(String::isNotEmpty)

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
        minecraftVersions.addAll(supportedMcVersions.mapNotNull { if (it.contains('-')) null else it })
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
            groupId = "dev.nyon"
            artifactId = property("mod.name").toString()
            version = project.version.toString()
            from(components["java"])
        }
    }
}

fun <T> prop(property: String, required: Boolean = false, ifNull: () -> String? = { null }, block: (String) -> T?): T? {
    return ((System.getenv(property) ?: findProperty(property)?.toString())
        ?.takeUnless { it.isBlank() }
        ?: ifNull())
        .let { if (required && it == null) error("Property $property is required") else it }
        ?.let(block)
}
