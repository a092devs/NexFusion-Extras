import com.google.protobuf.gradle.proto
import groovy.xml.MarkupBuilder
import groovy.xml.XmlSlurper
import groovy.xml.slurpersupport.NodeChild
import org.gradle.kotlin.dsl.support.uppercaseFirstChar
import java.util.Properties

plugins {
    id("nexfusion.bundle")
    alias(libs.plugins.protobuf)
}

android {
    namespace = "io.github.a092devs.nexfusion.extras.patches"

    lint {
        abortOnError = false
    }

    testOptions {
        unitTests.all {
            it.maxHeapSize = "4g"
        }
    }

    defaultConfig {
        applicationId = "io.github.a092devs.nexfusion.extras"
        versionCode = 59
        versionName = "1.0.60"
        buildConfigField("String", "PATCH_VERSION", "\"1.0.03\"")
    }

    val signingPropsFile = rootProject.file("signing.properties")
    val signingProps = Properties()
    val hasReleaseSigning = if (signingPropsFile.exists()) {
        signingPropsFile.inputStream().use { signingProps.load(it) }
        val ksPath = signingProps.getProperty("KEYSTORE_FILE", "")
        ksPath.isNotBlank() && file(ksPath).exists()
    } else {
        false
    }
    if (hasReleaseSigning) {
        signingConfigs {
            create("release") {
                storeFile = file(signingProps.getProperty("KEYSTORE_FILE"))
                storePassword = signingProps.getProperty("KEYSTORE_PASSWORD")
                keyAlias = signingProps.getProperty("KEYSTORE_ALIAS")
                keyPassword = signingProps.getProperty("KEYSTORE_ALIAS_PASSWORD")
            }
        }
    }
    buildTypes {
        getByName("release") {
            signingConfig = signingConfigs.getByName(if (hasReleaseSigning) "release" else "debug")
        }
    }
    packaging {
        resources {
            excludes += listOf(
                "META-INF/**",
                "kotlin/**",
                "**.bin",
                "**/*.proto",
                "**/*.textproto",
            )
        }
        jniLibs {
            excludes += listOf(
                "**/x86/**",
                "**/x86_64/**",
                "**/riscv64/**",
            )
        }
    }
    sourceSets {
        named("main") {
            val srcDirs = arrayOf(
                "src/main/java",
            )
            java.directories += srcDirs
            kotlin.directories += srcDirs
        }
    }
}

nexfusionBundle {
    entry = "io.github.a092devs.nexfusion.extras.ExtrasPatches"
    author = "a092devs"
    descriptionResource = "bundle_description"
    resourcePackageId = 0x4f
    compatibilitySeries = "3.6"
    minManagerVersion = ""
}

dependencies {
    compileOnly(libs.nexfusion.patcher)
    compileOnly(project(":stub"))
    compileOnly("androidx.core:core:1.15.0")
    implementation(libs.annotation)
    implementation(libs.gson)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.javascriptengine)
    implementation(libs.protobuf.javalite)
    implementation(libs.collections4)
    implementation(libs.lang3)
    implementation(libs.hiddenapi)
    runtimeOnly(libs.dexkit)
}

// Fingerprint tests run against the APKs in `binaries/`, named `<package name>…apk`.
android.sourceSets.named("test") {
    java.directories += "../testing/java"
    kotlin.directories += "../testing/java"
}
tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    systemProperty("java.library.path", file("../testing/jniLibs").path)
}

dependencies {
    testImplementation(libs.nexfusion.patcher)
    testImplementation(kotlin("test-junit5"))
    testImplementation("org.jetbrains.kotlin:kotlin-reflect:1.9.20")
    testImplementation(libs.junit.jupiter.params)
    testImplementation(libs.jadx.core)
    testImplementation(libs.slf4j.simple)
}