pluginManagement { repositories { gradlePluginPortal(); google(); mavenCentral() } }
dependencyResolutionManagement {
    repositories {
        google {
            content {
                includeGroupAndSubgroups("androidx")
                includeGroupAndSubgroups("com.android")
            }
        }
        mavenCentral()
    }
}
rootProject.name = "Android-XML-Viewer"
include(":desktop-app", ":xml-core", ":drawable-engine", ":layout-engine", ":resource-engine", ":platform-integration")
