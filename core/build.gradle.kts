import org.jetbrains.kotlin.gradle.targets.js.nodejs.NodeJsEnvSpec
import org.jetbrains.kotlin.gradle.targets.js.npm.NpmExtension
import org.jetbrains.kotlin.gradle.dsl.JsModuleKind
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("multiplatform")
}

kotlin {
    sourceSets {
        commonTest.dependencies { implementation(kotlin("test")) }
    }

    // The app consumes a plain JVM jar. The parser needs no Android SDK.
    jvm {
        compilerOptions.jvmTarget.set(JvmTarget.JVM_17)
    }
    js {
        nodejs { testTask { useMocha { timeout = "20s" } } }
        outputModuleName.set("add")
        binaries.executable()
        compilerOptions {
            moduleKind.set(JsModuleKind.MODULE_ES)
            target.set("es2015")
            sourceMap.set(false)
            sourceMapEmbedSources.unsetConvention()
            freeCompilerArgs.add("-Xgenerate-dts")
            // the numbers of 64 bits as the browser's own, not a class of Kotlin's: it is 1 KB less on the web, which has
            // a threshold for this module (web/scripts/check-size.mjs)
            freeCompilerArgs.add("-Xes-long-as-bigint")
        }
    }
}

// Use system Node for JS test tasks. Keep FAIL_ON_PROJECT_REPOS for Android.
listOf(rootProject, project).forEach { p ->
    p.extensions.configure<NodeJsEnvSpec> { download.set(false) }
}

// The npm lock of the JS tests lives here, with the module it is for, not at the root.
rootProject.extensions.configure<NpmExtension> { lockFileDirectory.set(layout.projectDirectory.dir("kotlin-js-store")) }

// Export only the production ESM, its declarations and the cases consumed by Vitest.
// Neither building Android nor exporting the module involves an npm install.
tasks.register<Sync>("exportAdd") {
    group = "build"
    description = "Prepare the Add module for Pallino Web"
    from(tasks.named("compileProductionExecutableKotlinJs")) {
        include("add.mjs", "add.d.mts")
        into("dist")
    }
    from("contracts") { into("contracts") }
    from(rootProject.file("LICENSE"))
    into(layout.buildDirectory.dir("web"))
}
