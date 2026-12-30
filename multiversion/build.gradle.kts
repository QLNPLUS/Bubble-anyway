plugins { java }
// Only Fabric needs a Yarn advancement-toast accessor. Network, lifecycle,
// GPU hooks and optional provider adapters stay in their owning loader project.
tasks.register<Sync>("exportBubbleSources") {
    from(sourceSets.main.get().java)
    if (!project.name.startsWith("fabric-")) exclude("com/bubbleanyway/client/mixin/AdvancementToastAccessor.java")
    into(layout.buildDirectory.dir("bubble-export"))
}
