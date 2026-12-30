plugins { java }
// Take only Stonecutter's selected source set, not the transition project's legacy sources.
tasks.register<Sync>("pilotExport") {
    val source = sourceSets.main.get().java
    from(source)
    into(layout.buildDirectory.dir("pilot-export"))
}
