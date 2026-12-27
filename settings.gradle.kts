pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
// Android resource outputs can contain absolute manifest paths from the producing worktree.
buildCache {
    local { directory = rootDir.resolve(".gradle/build-cache") }
}

rootProject.name = "Companion"
include(":app")
