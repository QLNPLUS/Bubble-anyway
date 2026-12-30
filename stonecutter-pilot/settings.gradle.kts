pluginManagement { repositories { gradlePluginPortal(); mavenCentral(); maven("https://maven.kikugie.dev/releases") } }
plugins { id("dev.kikugie.stonecutter") version "0.10.2" }
rootProject.name = "bubble-fabric-preprocess"
stonecutter { create(rootProject) { versions("1.20.1", "1.21.1"); vcsVersion = "1.20.1" } }
