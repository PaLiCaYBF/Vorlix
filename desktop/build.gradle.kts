import org.jetbrains.compose.desktop.application.dsl.TargetFormat
plugins { kotlin("jvm"); id("org.jetbrains.compose"); id("org.jetbrains.kotlin.plugin.compose") }
kotlin { jvmToolchain(17) }
dependencies { implementation(project(":core")); implementation(compose.desktop.currentOs); implementation(compose.material3) }
compose.desktop.application {
    mainClass = "MainKt"
    nativeDistributions {
        targetFormats(TargetFormat.Exe)
        packageName = "VORLIX"; packageVersion = "1.0.2"; includeAllModules = true
        windows {
            iconFile.set(project.file("icon.ico")); menu = true; shortcut = true; perUserInstall = true
            upgradeUuid = "6f1c2a9e-4b7d-4f0a-9c3e-2d8b5a1e7c41"
        }
    }
}
