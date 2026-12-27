// Voxelyn Carry. The plugin sets up Java, the Voxelyn API, Minecraft, the manifest check and the run tasks.
plugins {
    id("net.voxelyn.mod")
}

version = providers.gradleProperty("modVersion").get()
group = "net.voxelyn.carry"

tasks.jar {
    archiveBaseName.set("voxelyn-carry")
    // LGPL: the licence texts and the notice of changes travel with every copy of the jar.
    from(files("LICENSE", "COPYING", "COPYING.LESSER", "NOTICE.md")) { into("META-INF/licenses/voxelyn-carry") }
}
