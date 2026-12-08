import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.*
import org.gradle.kotlin.dsl.support.uppercaseFirstChar
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Instant

plugins {
    base
    alias(libs.plugins.kotlin) apply false
    alias(libs.plugins.kotlinx.serialization) apply false
    alias(libs.plugins.fabric.loom) apply false
    alias(libs.plugins.moddev) apply false
    alias(libs.plugins.mod.publish)
}

buildscript {
    repositories { mavenCentral() }
    dependencies {
        classpath("org.jetbrains.kotlinx:kotlinx-serialization-json:1.10.0")
    }
}

private data class Field(val name: String, val value: String, val inline: Boolean)

private data class Embed(
    val title: String, val description: String, val timestamp: String, val color: Int, val fields: List<Field>
)

private data class DiscordWebhook(
    val username: String, val avatarUrl: String, val embeds: List<Embed>
)

val modTargets = project(":mod").subprojects
val releaseTargets = modTargets + project(":paper")
val majorVersion = property("mod.major-version").toString()
val betaVersion = property("mod.beta").toString().toInt()
val featureVersion = "$majorVersion${if (betaVersion != 0) "-beta$betaVersion" else ""}"
val slug = property("mod.slug").toString()
val repo = property("mod.repo").toString()
val avatar = property("mod.icon-url").toString()
val color = property("mod.color").toString().toInt()
val supportedLoaders = property("mod.supported-loaders").toString().split(',').map(String::uppercaseFirstChar)
val supportedMinecraftVersions = releaseTargets.flatMap { target ->
    target.property("vers.supportedMcVersions").toString()
        .split(',').map(String::trim).filter(String::isNotEmpty)
}.distinct()

tasks {
    named("build") {
        description = "Build every mod and plugin target"
        dependsOn(modTargets.map { "${it.path}:build" })
        dependsOn(":paper:build")
    }

    register("releaseAllPlatforms") {
        group = "publishing"
        description = "Release every mod and plugin target"
        dependsOn(modTargets.map { "${it.path}:releaseMod" })
        dependsOn(":paper:releasePlugin")
    }

    register("postUpdate") {
        group = "publishing"

        val url = providers.environmentVariable("DISCORD_WEBHOOK").orNull ?: return@register
        val roleId = providers.environmentVariable("DISCORD_ROLE_ID").orNull ?: return@register
        val changelogText = rootProject.file("changelog.md").readText()

        val webhook = DiscordWebhook(
            username = "${rootProject.name} Release Notifier", avatarUrl = avatar, embeds = listOf(
                Embed(
                    title = "v$featureVersion of ${rootProject.name} released!",
                    description = "# Changelog\n$changelogText",
                    timestamp = Instant.now().toString(),
                    color = color,
                    fields = listOf(
                        Field(
                            "Supported versions", supportedMinecraftVersions.joinToString(), false
                        ),
                        Field(
                            "Supported loaders", supportedLoaders.joinToString(), false
                        ),
                        Field("Modrinth", "https://modrinth.com/mod/$slug", true),
                        Field("CurseForge", "https://www.curseforge.com/minecraft/mc-mods/better-boat-movement", true),
                        Field("GitHub", "https://github.com/$repo", true)
                    )
                )
            )
        )

        @OptIn(ExperimentalSerializationApi::class)
        val embedsJson = buildJsonArray {
            webhook.embeds.map { embed ->
                add(buildJsonObject {
                    put("title", embed.title)
                    put("description", embed.description)
                    put("timestamp", embed.timestamp)
                    put("color", embed.color)
                    putJsonArray("fields") {
                        addAll(embed.fields.map { field ->
                            buildJsonObject {
                                put("name", field.name)
                                put("value", field.value)
                                put("inline", field.inline)
                            }
                        })
                    }
                })
            }
        }

        val json = buildJsonObject {
            put("username", webhook.username)
            put("avatar_url", webhook.avatarUrl)
            put("content", "<@&$roleId>")
            put("embeds", embedsJson)
        }

        val jsonString = Json.encodeToString(json)
        HttpClient.newHttpClient().send(
            HttpRequest.newBuilder(URI.create(url)).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(jsonString)).build(), HttpResponse.BodyHandlers.ofString()
        )
    }
}

publishMods {
    version = featureVersion
    displayName = "v$featureVersion"
    changelog = buildString {
        append("# v$featureVersion\n")
        if (betaVersion != 0) appendLine("### As this is still a beta version, this version can contain bugs. Feel free to report ANY misbehaviours and errors!")
        append(rootProject.file("changelog.md").readText())
    }
    type = if (betaVersion != 0) BETA else STABLE

    github {
        repository = repo
        accessToken = providers.environmentVariable("GITHUB_TOKEN")
        commitish = property("mod.main-branch").toString()
        allowEmptyFiles = true
    }
}
