plugins { kotlin("jvm") }

kotlin { jvmToolchain(21) }

dependencies {
    implementation("org.apache.xmlgraphics:batik-transcoder:1.18")
    implementation("org.apache.xmlgraphics:batik-codec:1.18")
    testImplementation(kotlin("test-junit"))
}
