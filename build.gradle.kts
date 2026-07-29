plugins {
    java
}

group = "com.creep33"
// 0.2.0 rewrote how Burp's extension list is written to. The version is also
// what lets a circuit breaker tripped by an older, buggier build clear itself.
version = "0.2.0"

repositories {
    mavenCentral()
}

dependencies {
    // Provided by Burp at runtime — must never be bundled into the extension jar.
    compileOnly("net.portswigger.burp.extensions:montoya-api:2025.5")

    implementation("com.google.code.gson:gson:2.11.0")

    testImplementation("net.portswigger.burp.extensions:montoya-api:2025.5")
    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

java {
    // Burp ships a modern JRE, but extensions are compiled for 17 so they load on
    // every supported Burp release. `release` avoids needing a JDK 17 installed.
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(17)
    options.encoding = "UTF-8"
    options.compilerArgs.add("-Xlint:all,-serial,-processing,-try")
}

tasks.processResources {
    val tokens = mapOf("version" to project.version.toString())
    inputs.properties(tokens)
    filesMatching("burpcem-build.properties") {
        expand(tokens)
    }
}

// Fat jar: Gson is bundled so the extension has no external dependencies.
// Burp isolates each extension in its own classloader, so bundling a common
// library cannot clash with other extensions.
tasks.jar {
    // Deliberately unversioned. Burp stores an absolute path to the jar, so a
    // version in the file name would break that entry on every release and make
    // the user re-add the extension by hand each time.
    archiveFileName.set("burp-community-extensions.jar")
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    manifest {
        attributes(
            "Implementation-Title" to "Burp Community Extensions Manager",
            "Implementation-Version" to project.version
        )
    }
    from({
        configurations.runtimeClasspath.get()
            .filter { it.name.endsWith(".jar") }
            .map { zipTree(it) }
    }) {
        exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "META-INF/MANIFEST.MF")
        exclude("module-info.class")
    }
}

tasks.test {
    useJUnitPlatform()
    testLogging {
        events("failed", "skipped")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
