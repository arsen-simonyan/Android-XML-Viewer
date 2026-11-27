import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
}

kotlin { jvmToolchain(21) }
dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material)
    implementation(project(":xml-core"))
    implementation(project(":drawable-engine"))
    implementation(project(":resource-engine"))
    implementation(project(":layout-engine"))
    implementation(project(":platform-integration"))
    testImplementation(kotlin("test-junit"))
}
val workerBundle = project(":layout-engine").layout.buildDirectory.dir("install/layout-engine")
val distributionResources = layout.buildDirectory.dir("distribution-resources")
val licenseSources = configurations.create("licenseSources") { isTransitive = false }
dependencies.add(licenseSources.name, "org.jetbrains.intellij.deps:trove4j:1.0.20200330:sources@jar")
val stageDistribution = tasks.register<Sync>("stageDistribution") {
    dependsOn(":layout-engine:installDist")
    into(distributionResources.map { it.dir("common") })
    into("layout-engine") { from(workerBundle) }
    from(rootProject.file("THIRD-PARTY-NOTICES.md"))
    into("licenses") { from(rootProject.file("licenses")) }
    into("licenses/sources") { from(licenseSources) }
}
tasks.matching { it.name == "prepareAppResources" || it.name == "run" }.configureEach {
    dependsOn(stageDistribution)
}

val openWithRegistration = rootProject.file("packaging/windows/open-with.js")
val desktopEntry = rootProject.file("packaging/linux/multiple-documents.sh")
tasks.matching { it.name == "packageDeb" }.configureEach {
    inputs.file(desktopEntry)
    doLast {
        val packageFile = outputs.files.asFileTree.matching { include("**/*.deb") }.files.single()
        providers.exec {
            commandLine("bash", desktopEntry.absolutePath, packageFile.absolutePath)
        }.result.get().assertNormalExitValue()
    }
}
tasks.matching { it.name == "packageMsi" }.configureEach {
    inputs.file(openWithRegistration)
    doLast {
        val packageFile = outputs.files.asFileTree.matching { include("**/*.msi") }.files.single()
        providers.exec {
            commandLine("cscript", "//nologo", openWithRegistration.absolutePath, packageFile.absolutePath)
        }.result.get().assertNormalExitValue()
    }
}

compose.desktop {
    application {
        mainClass = "app.androidxml.viewer.MainKt"
        jvmArgs += listOf("-Djdk.attach.allowAttachSelf=true", "-XX:+EnableDynamicAgentLoading")
        nativeDistributions {
            targetFormats(TargetFormat.Deb, TargetFormat.Msi, TargetFormat.Dmg)
            packageName = "Android XML Viewer"
            packageVersion = providers.gradleProperty("appVersion").orElse("1.1.0").get()
            description = "View Android layouts, drawables and XML resources"
            vendor = "Android XML Viewer"
            includeAllModules = true
            appResourcesRootDir.set(distributionResources)
            linux {
                packageName = "android-xml-viewer"
                menuGroup = "Graphics"
                debMaintainer = "Android XML Viewer <support@example.invalid>"
                iconFile.set(rootProject.file("packaging/icons/app.png"))
                shortcut = true
                fileAssociation("application/xml", "xml", "XML document")
                fileAssociation("image/svg+xml", "svg", "SVG image")
            }
            windows {
                menu = true
                shortcut = true
                perUserInstall = true
                iconFile.set(rootProject.file("packaging/icons/app.ico"))
                upgradeUuid = "28a886da-43bc-4a77-a4cd-a6fc236c5db2"
            }
            macOS {
                bundleID = "app.androidxml.viewer"
                minimumSystemVersion = "11.0"
                iconFile.set(rootProject.file("packaging/icons/app.icns"))
                infoPlist { extraKeysRawXml = rootProject.file("packaging/macos/document-types.xml").readText() }
            }
        }
    }
}
