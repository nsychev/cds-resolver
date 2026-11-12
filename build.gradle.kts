plugins {
    application
    java
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.shadow)
    alias(libs.plugins.kotlinter)
}

group = "org.icpclive.resolver"
version = "1.0.0"

kotlin {
    jvmToolchain(21)
}

application {
    mainClass.set("org.icpclive.resolver.ApplicationKt")
}

repositories {
    mavenCentral()
    maven("https://jitpack.io") {
        group = "com.github.icpc.live-v3"
    }
}

dependencies {
    implementation(libs.bundles.ktor)
    implementation(libs.logback)
    implementation(libs.live.cds)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.ktor.server.test.host)
    testImplementation(libs.ktor.client.websockets)
    testImplementation(libs.ktor.client.content.negotiation)
    testImplementation(libs.kotlin.test.junit5)
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.launcher)
}

tasks.register<Exec>("downloadLive") {
    description = "Downloads ICPC Live repository"
    group = "release"

    val repoUrl = "https://github.com/icpc/live-v3.git"
    val tag = "v" + libs.versions.live.get()
    val targetDirectory = "build/live"

    doFirst {
        delete(targetDirectory)
    }

    commandLine(
        "git", "clone", "--depth", "1",
        "--branch", tag,
        repoUrl, targetDirectory,
    )

    workingDir = projectDir

    outputs.dir(targetDirectory)
    outputs.cacheIf { true }
}

tasks {
    named<Test>("test") {
        useJUnitPlatform()
    }

    jar {
        archiveClassifier = "plain"
    }

    shadowJar {
        // Shadow 9 defaults to EXCLUDE, which drops duplicate META-INF/services before merging
        duplicatesStrategy = DuplicatesStrategy.INCLUDE
        mergeServiceFiles()
        archiveClassifier = null
    }

    processResources {
        if (providers.gradleProperty("resolver.embedFrontend").orNull == "true") {
            from(project(":frontend").tasks.named("pnpm_run_build")) {
                into("frontend")
            }
        }
    }

    val emptyJson = register("emptyJson") {
        val file = project.layout.buildDirectory.file("empty.json")
        outputs.file(file)
        doLast {
            file.get().asFile.writeText("{\n}\n")
        }
    }

    val emptyJsonArray = register("emptyJsonArray") {
        val file = project.layout.buildDirectory.file("empty-array.json")
        outputs.file(file)
        doLast {
            file.get().asFile.writeText("[\n]\n")
        }
    }

    val resolverArchive = register<Sync>("resolverArchive") {
        group = "release"
        dependsOn("downloadLive")
        destinationDir = project.layout.buildDirectory.dir("archive").get().asFile

        val liveDir = project.layout.buildDirectory.dir("live").get().asFile
        val configDir = File(liveDir, "config")
        val userArchiveDir = File(liveDir, "src/user-archive")

        from(File(configDir, "_examples")) {
            includeEmptyDirs = false
            include("codeforces/**")
            include("clics/**")
            include("cms/**")
            include("pcms/**")
            include("yandex/**")
            into("examples/config")
        }

        from(configDir) {
            into("examples")
            include("creds.json.example")
            rename { it.removeSuffix(".example") }
        }

        from(project.tasks.shadowJar) {
            rename { "resolver.jar" }
        }

        from("src/main/resources/award.svg") {
            into("examples")
        }

        from("src/main/resources/visual-config.json") {
            into("examples")
        }

        val vscodeDir = File(userArchiveDir, "vscode")
        if (vscodeDir.exists()) {
            from(vscodeDir) {
                into(".vscode")
            }
        }

        val cdsJar = configurations.compileClasspath.get().find { it.name.contains("org.icpclive.cds.full") }
        if (cdsJar != null) {
            from(zipTree(cdsJar)) {
                include("schemas/*.schema.json")
                into(".vscode")
            }
        }

        fun emptyJson(dir: String, name: String, task: TaskProvider<Task> = emptyJson) = from(task) {
            into(dir)
            rename { "$name.json" }
        }

        emptyJson("config", "settings")
        emptyJson("config", "advanced", emptyJsonArray)
        emptyJson("", "creds")

        from("release-archive")

        filesMatching("**/*.sh") {
            permissions { unix("0755") }
        }
    }

    register<Zip>("release") {
        group = "release"
        dependsOn(resolverArchive)
        from(resolverArchive)
        filesMatching("**/*.sh") {
            permissions { unix("0755") }
        }
        archiveFileName = "resolver-$version.zip"
        destinationDirectory = project.layout.buildDirectory.dir("artifacts")

        doFirst {
            mkdir("artifacts")
        }
    }
}
