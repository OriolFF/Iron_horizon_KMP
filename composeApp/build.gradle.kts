import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

kotlin {
    jvmToolchain(17)
    androidTarget { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

    listOf(iosArm64(), iosSimulatorArm64()).forEach { iosTarget ->
        iosTarget.binaries.framework {
            baseName = "ComposeApp"
            isStatic = true
        }
    }

    jvm()

    sourceSets {
        commonMain.dependencies {
            implementation(projects.core)
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.ui)
            implementation(libs.androidx.lifecycle.runtimeCompose)
        }
        androidMain.dependencies {
            implementation(libs.androidx.activity.compose)
        }
        jvmMain.dependencies {
            implementation(compose.desktop.currentOs)
            implementation(libs.kotlinx.coroutinesSwing)
        }
        commonTest.dependencies { implementation(libs.kotlin.test) }
    }
}

android {
    namespace = "com.uriolus.ironhorizon"
    compileSdk = libs.versions.android.compileSdk.get().toInt()
    defaultConfig {
        applicationId = "com.uriolus.ironhorizon"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        versionCode = 1
        versionName = "0.1"
    }
    packaging { resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" } }
    buildTypes { getByName("release") { isMinifyEnabled = false } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

compose.desktop {
    application {
        mainClass = "com.uriolus.ironhorizon.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Dmg)
            packageName = "IronHorizon"
            packageVersion = "1.0.0"
            description = "IRON HORIZON, a vector tank battle"
            macOS {
                bundleID = "com.uriolus.ironhorizon"
                iconFile.set(rootProject.file("branding/IronHorizon.icns"))
            }
        }
    }
}

// ./gradlew :composeApp:screenshot -Pout=screenshots/x.png -Psize=2400x1080 -Pframes=60
tasks.register<JavaExec>("screenshot") {
    group = "verification"
    description = "Renders the desktop app offscreen and saves a PNG"
    val jvm = kotlin.jvm()
    dependsOn(jvm.compilations["main"].compileTaskProvider)
    classpath(jvm.compilations["main"].output.allOutputs, jvm.compilations["main"].runtimeDependencyFiles)
    mainClass.set("com.uriolus.ironhorizon.MainKt")
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(17)) })
    workingDir = rootDir
    args(
        "--screenshot", (project.findProperty("out") ?: "screenshots/desktop.png").toString(),
        "--size", (project.findProperty("size") ?: "1200x800").toString(),
        "--frames", (project.findProperty("frames") ?: "60").toString(),
    )
    // extra flags, e.g. -Pflags="--showcase 1 --seed 7"
    (project.findProperty("flags") as String?)?.split(" ")?.filter { it.isNotBlank() }?.let { args(it) }
}
