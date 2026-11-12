import com.github.gradle.node.pnpm.task.PnpmTask

plugins {
    alias(libs.plugins.node)
}

// With `-Pnpm.download=false` the node and pnpm already on PATH are used as they are. Pinning
// pnpmVersion in that mode would make Gradle install pnpm through npm, which a standalone pnpm
// installation does not provide.
val downloadNode = rootProject.findProperty("npm.download") == "true"

node {
    version.set("24.22.2")
    if (downloadNode) {
        pnpmVersion.set("12.18.0")
    }
    download.set(downloadNode)
}

fun TaskContainerScope.pnpmBuild(name: String, configure: PnpmTask.(Directory) -> Unit = {}) = named<PnpmTask>(name) {
    outputs.cacheIf { true }
    environment.set(mapOf("BUILD_PATH" to "build"))
    inputs.dir(layout.projectDirectory.dir("src"))
    inputs.file(layout.projectDirectory.file("index.html"))
    inputs.file(layout.projectDirectory.file("package.json"))
    inputs.file(layout.projectDirectory.file("pnpm-lock.yaml"))
    inputs.file(layout.projectDirectory.file("tsconfig.json"))
    inputs.file(layout.projectDirectory.file("tsconfig.node.json"))
    inputs.file(layout.projectDirectory.file("tsconfig.app.json"))
    inputs.file(layout.projectDirectory.file("vite.config.ts"))
    outputs.dir(layout.projectDirectory.dir("dist"))
    configure(layout.projectDirectory)
}

tasks {
    named("pnpmSetup") {
        enabled = downloadNode
    }

    val buildApp = pnpmBuild("pnpm_run_build")
    register<Task>("build") {
        dependsOn(buildApp)
    }
}
