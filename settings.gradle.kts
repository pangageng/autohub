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
        maven { url = uri("https://jitpack.io") }
        maven { url = uri("https://maven.mozilla.org/maven2/") }
        // sherpa-onnx hanya diterbitkan di rilis GitHub-nya
        ivy {
            url = uri("https://github.com/k2-fsa/sherpa-onnx/releases/download/")
            patternLayout { artifact("v[revision]/[module]-[revision].[ext]") }
            metadataSources { artifact() }
            content { includeModule("k2fsa", "sherpa-onnx") }
        }
    }
}
rootProject.name = "AutoHub"
include(":app")
