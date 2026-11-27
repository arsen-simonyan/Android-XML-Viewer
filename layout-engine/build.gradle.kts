plugins { kotlin("jvm") }

kotlin { jvmToolchain(21) }

val worker = sourceSets.create("worker")
val layoutlibVersion = "16.2.3"
val nativeRuntime = configurations.create("nativeRuntime") { isTransitive = false }
val frameworkResources = configurations.create("frameworkResources") { isTransitive = false }
val constraintLibrary = configurations.create("constraintLibrary") { isTransitive = false }
val architecture = System.getProperty("os.arch").lowercase()
val operatingSystem = System.getProperty("os.name").lowercase()
val nativeClassifier = when {
    operatingSystem.startsWith("mac") && architecture in listOf("arm64", "aarch64") -> "mac-arm"
    operatingSystem.startsWith("mac") && architecture in listOf("x86_64", "amd64") -> "mac"
    operatingSystem.startsWith("windows") && architecture in listOf("x86_64", "amd64") -> "win"
    operatingSystem.startsWith("linux") && architecture in listOf("x86_64", "amd64") -> "linux"
    else -> error("Layoutlib is unavailable for $operatingSystem/$architecture")
}

dependencies {
    implementation(project(":xml-core"))
    add(worker.implementationConfigurationName, sourceSets.main.get().output)
    add(worker.implementationConfigurationName, project(":xml-core"))
    add(worker.implementationConfigurationName, project(":resource-engine"))
    add(worker.implementationConfigurationName, "app.cash.paparazzi:paparazzi:2.0.0-alpha05.1")
    add(worker.implementationConfigurationName, "com.android.tools.layoutlib:layoutlib:$layoutlibVersion@jar")
    add(worker.runtimeOnlyConfigurationName, "androidx.constraintlayout:constraintlayout-core:1.1.1")
    add(nativeRuntime.name, "com.android.tools.layoutlib:layoutlib-runtime:$layoutlibVersion:$nativeClassifier@jar")
    add(frameworkResources.name, "com.android.tools.layoutlib:layoutlib-resources:$layoutlibVersion@jar")
    add(constraintLibrary.name, "androidx.constraintlayout:constraintlayout:2.2.1@aar")
    testImplementation(kotlin("test-junit"))
}

val workerJar = tasks.register<Jar>("workerJar") {
    archiveBaseName.set("layout-worker")
    from(worker.output, sourceSets.main.get().output)
}

val generatedR = layout.buildDirectory.dir("generated/constraint-r")
val generateConstraintR = tasks.register("generateConstraintR") {
    inputs.files(constraintLibrary)
    outputs.dir(generatedR)
    doLast {
        val symbols = zipTree(constraintLibrary.singleFile).matching { include("R.txt") }.singleFile
            .readLines().filter(String::isNotBlank).map { it.split(' ', limit = 4) }
        val ids = symbols.filter { it[0] == "int" && it[1] != "styleable" }.groupBy { it[1] }
            .entries.flatMapIndexed { type, (_, entries) ->
                entries.mapIndexed { index, symbol -> symbol[2] to (0x7f010000 + type * 0x10000 + index) }
            }.toMap()
        val styleable = symbols.filter { it[1] == "styleable" }
        val output = generatedR.get().file("androidx/constraintlayout/widget/R.java").asFile
        output.parentFile.mkdirs()
        output.writeText(buildString {
            appendLine("package androidx.constraintlayout.widget;")
            appendLine("public final class R {")
            symbols.groupBy { it[1] }.forEach { (type, entries) ->
                appendLine("  public static final class $type {")
                entries.forEach { (syntax, _, name, raw) ->
                    val value = if (syntax == "int[]") {
                        val array = raw.removePrefix("{").removeSuffix("}").split(',').map { it.trim() }.toMutableList()
                        styleable.filter { it[0] == "int" && it[2].startsWith("${name}_") }.forEach {
                            val index = it[3].toInt()
                            val attr = it[2].removePrefix("${name}_")
                            if (index in array.indices && array[index] == "0x0" && attr in ids) {
                                array[index] = ids.getValue(attr).toString()
                            }
                        }
                        "{${array.joinToString()}}"
                    } else if (type == "styleable") raw else ids.getValue(name).toString()
                    appendLine("    public static final $syntax $name = $value;")
                }
                appendLine("  }")
            }
            appendLine("}")
        })
    }
}
worker.java.srcDir(files(generatedR).builtBy(generateConstraintR))

val installDist = tasks.register<Sync>("installDist") {
    into(layout.buildDirectory.dir("install/layout-engine"))
    into("lib") {
        from(workerJar)
        from(configurations.named(worker.runtimeClasspathConfigurationName).map { files -> files.filter(File::isFile) })
        from(constraintLibrary.map { zipTree(it).matching { include("classes.jar") } }) {
            rename("classes.jar", "constraintlayout-2.2.1.jar")
        }
    }
    into("layoutlib/runtime") { from(nativeRuntime.map { zipTree(it) }) }
    into("layoutlib/framework") { from(frameworkResources.map { zipTree(it) }) }
    into("layoutlib/constraintlayout") { from(constraintLibrary.map { zipTree(it).matching { include("res/**") } }) }
}

tasks.test {
    dependsOn(installDist)
    inputs.dir(installDist.map { it.destinationDir }).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.dir(rootProject.file("samples")).withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("xmlviewer.worker.bundle", installDist.map { it.destinationDir }.get())
    systemProperty("xmlviewer.samples", rootProject.file("samples"))
}
