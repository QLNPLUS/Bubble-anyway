pluginManagement { repositories { gradlePluginPortal(); mavenCentral(); maven("https://maven.kikugie.dev/releases") } }
plugins { id("dev.kikugie.stonecutter") version "0.10.2" }
rootProject.name = "bubble-multiversion"
stonecutter { create(rootProject) {
    // Loader is part of the node ID; the actual Minecraft version is the comparison value.
    rootDir.parentFile.listFiles().orEmpty().sortedBy { it.name }.forEach { target ->
        val props = java.util.Properties()
        val config = target.resolve("gradle.properties")
        if (config.isFile && target.name.substringBefore('-') in setOf("forge","fabric","neoforge")) {
            config.reader(Charsets.UTF_8).use { props.load(it) }
            version(target.name, props.getProperty("minecraft_version"))
        }
    }
    vcsVersion = "fabric-1.20.1"
} }
