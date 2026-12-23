pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "AiHubGmailTriage"
include(":app")

// Links directly to the sibling ai-hub repository's :aihost-contract module
// while PROTOCOL_VERSION = 1 is evolving. Replace with a Maven dependency once published.
val siblingContractDir = file("../ai-hub/android/aihost-contract")
if (siblingContractDir.exists()) {
    include(":aihost-contract")
    project(":aihost-contract").projectDir = siblingContractDir
}
