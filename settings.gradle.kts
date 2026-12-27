// Voxelyn Carry builds against a checkout of the Voxelyn loader repo: by default the folder next to this one,
// or wherever -PvoxelynDir (or voxelynDir in gradle.properties) points.
pluginManagement {
    val platform = providers.gradleProperty("voxelynDir").getOrElse("../inecraft-modapi")
    includeBuild("$platform/gradle-plugin")
}

rootProject.name = "voxelyn-carry"

includeBuild(providers.gradleProperty("voxelynDir").getOrElse("../inecraft-modapi"))
