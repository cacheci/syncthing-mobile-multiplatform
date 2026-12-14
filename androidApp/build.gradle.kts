import com.android.build.api.artifact.ArtifactTransformationRequest
import com.android.build.api.artifact.SingleArtifact
import com.android.build.api.variant.FilterConfiguration
import com.android.build.api.variant.impl.VariantOutputImpl
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.io.ByteArrayOutputStream
import java.util.Properties

/** 提交总数，用作 versionCode（等价于 `git rev-list --count HEAD`）。 */
fun Project.getGitVersionCode(): Int =
    providers.exec {
        commandLine("git", "rev-list", "--count", "HEAD")
    }.standardOutput.asText.get().trim().toInt()

abstract class BuildBuiltInSyncthingTask : Exec() {
    @get:OutputDirectory
    abstract val jniLibsDirectory: DirectoryProperty
}

abstract class SyncAboutLibrariesMetadataTask : DefaultTask() {
    @get:Input
    abstract val syncthingVersion: Property<String>

    @get:Input
    abstract val syncthingCommit: Property<String>

    @get:OutputFile
    abstract val syncthingMetadataFile: RegularFileProperty

    @get:OutputFile
    abstract val appMetadataFile: RegularFileProperty

    @TaskAction
    fun sync() {
        val version = syncthingVersion.get()
        val commit = syncthingCommit.get()
        syncthingMetadataFile.get().asFile.writeText(
            """
            {
              "uniqueId": "native:syncthing",
              "artifactVersion": "$version ($commit)",
              "name": "Syncthing Core",
              "description": "The Syncthing continuous file synchronization program embedded as the Android core.",
              "website": "https://github.com/syncthing/syncthing/tree/$commit",
              "developers": [
                {
                  "name": "The Syncthing Authors"
                }
              ],
              "licenses": [
                "MPL-2.0"
              ]
            }
            """.trimIndent() + "\n",
        )
        appMetadataFile.get().asFile.writeText(
            """
            {
              "uniqueId": "app:syncthing-gui",
              "artifactVersion": "$version",
              "name": "SyncthingMP",
              "description": "A Kotlin Multiplatform interface for Syncthing.",
              "website": "https://github.com/cacheci/syncthing-mobile-multiplatform",
              "developers": [
                {
                  "name": "CACHECI"
                }
              ],
              "licenses": [
                "syncthing-gui-mit"
              ]
            }
            """.trimIndent() + "\n",
        )
    }
}

// 当前使用的 AGP 9.5.3 签名 DSL 无法配置 APK Signature Scheme v3.2 混合签名。
// AGP 打包后，由 Build Tools 37.0.0 的 apksigner 对每个发布 APK 签名。
// API 36 及以下继续使用原发布签名者。API 37 起使用经典和 PQC 签名者，
// 两者各自的签名沿袭均从原发布签名者开始。
@UntrackedTask(because = "Release signing uses private credentials and must run for each requested build")
abstract class SignHybridApks : DefaultTask() {
    @get:InputDirectory
    abstract val inputApks: DirectoryProperty

    @get:OutputDirectory
    abstract val outputApks: DirectoryProperty

    @get:InputFile
    abstract val apksigner: RegularFileProperty

    @get:Optional
    @get:InputFile
    abstract val apksignerJava: RegularFileProperty

    @get:Input
    abstract val allowLegacySigningRollback: Property<Boolean>

    @get:Internal
    abstract val signingSettings: MapProperty<String, String>

    @get:Internal
    abstract val transformation: Property<ArtifactTransformationRequest<SignHybridApks>>

    @get:Inject
    abstract val execOperations: ExecOperations

    @TaskAction
    fun sign() {
        val settings = signingSettings.get()
        val passwords = mutableMapOf<String, String>()

        fun signer(prefix: String): List<String> {
            val path = "${prefix}KEYSTORE_PATH"
            val pass = "${prefix}KEYSTORE_PASS"
            val keyPass = "${prefix}KEY_PASSWORD"
            val store = File(settings[path] ?: error("Missing $path for APK signing"))
            require(store.isFile) { "Keystore configured by $path does not exist" }
            passwords[pass] = settings[pass] ?: error("Missing $pass for APK signing")
            passwords[keyPass] = settings[keyPass] ?: passwords.getValue(pass)
            return buildList {
                addAll(listOf("--ks", store.absolutePath, "--ks-pass", "env:$pass", "--key-pass", "env:$keyPass"))
                settings["${prefix}KEY_ALIAS"]?.let { addAll(listOf("--ks-key-alias", it)) }
            }
        }

        val release = signer("")
        val classical = signer("HYBRID_CLASSICAL_")
        val pqc = signer("HYBRID_PQC_")

        fun apksigner(vararg arguments: String): String {
            val output = ByteArrayOutputStream()
            execOperations.javaexec {
                apksignerJava.orNull?.asFile?.let { executable(it.absolutePath) }
                classpath(this@SignHybridApks.apksigner)
                mainClass.set("com.android.apksigner.ApkSignerTool")
                args(arguments.toList())
                environment(passwords)
                standardOutput = output
            }
            return output.toString(Charsets.UTF_8)
        }

        fun lineage(role: String, signer: List<String>): String {
            val path = temporaryDir.resolve("$role.lineage").absolutePath
            apksigner("rotate", "--out", path, "--old-signer", *release.toTypedArray(),
                "--set-installed-data", "true", "--set-permission", "true",
                "--set-rollback", allowLegacySigningRollback.get().toString(),
                "--new-signer", *signer.toTypedArray())
            return path
        }

        val classicalLineage = lineage("classical", classical)
        val pqcLineage = lineage("pqc", pqc)
        val output = outputApks.get().asFile
        output.mkdirs()
        transformation.get().submit(this) { artifact ->
            val signedApk = output.resolve(File(artifact.outputFile).name)
            apksigner("sign", "--hybrid-min-sdk-version", "37", "--alignment-preserved", "true",
                "--v4-signing-enabled", "false", "--debuggable-apk-permitted", "false", *release.toTypedArray(),
                "--next-signer", *classical.toTypedArray(), "--hybrid-signer-role", "classical", "--signer-lineage", classicalLineage,
                "--next-signer", *pqc.toTypedArray(), "--hybrid-signer-role", "pqc", "--signer-lineage", pqcLineage,
                "--in", artifact.outputFile, "--out", signedApk.absolutePath)
            apksigner("verify", "--max-sdk-version", "36", signedApk.absolutePath)
            val verification = apksigner("verify", "--verbose", "--min-sdk-version", "37", signedApk.absolutePath)
            check(verification.lineSequence().any { it == "Verified using v3.2 scheme (APK Signature Scheme v3.2): true" }) {
                "APK did not verify with v3.2 on Android 17: ${signedApk.name}"
            }
            signedApk
        }
    }
}

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.jetbrains.compose)
    alias(libs.plugins.aboutLibraries)
}

aboutLibraries {
    collect {
        configPath = file("aboutlibraries")
    }
    export {
        outputFile = file("../shared/src/commonMain/composeResources/files/aboutlibraries.json")
        variant = "release"
        prettyPrint = true
    }
    license {
        additionalLicenses.addAll("Apache-2.0", "MIT", "MPL-2.0")
    }
    library {
        mergePlatformArtifacts = true
    }
}

val golangToolchain = extensions.getByType<VersionCatalogsExtension>()
    .named("libs")
    .findVersion("golang-toolchain")
    .orElseThrow { GradleException("Missing golang-toolchain in the libs version catalog") }
    .requiredVersion

val syncthingVersion = libs.versions.syncthing.version.get()
val syncthingCommit = libs.versions.syncthing.commit.get()

val syncAboutLibrariesMetadata = tasks.register<SyncAboutLibrariesMetadataTask>("syncAboutLibrariesMetadata") {
    group = "documentation"
    description = "Sync AboutLibraries custom metadata with the configured Syncthing version"
    syncthingVersion.set(libs.versions.syncthing.version)
    syncthingCommit.set(libs.versions.syncthing.commit)
    syncthingMetadataFile.set(layout.projectDirectory.file("aboutlibraries/libraries/syncthing.json"))
    appMetadataFile.set(layout.projectDirectory.file("aboutlibraries/libraries/syncthing-gui.json"))
}

tasks.matching { task ->
    task.name.startsWith("exportLibraryDefinitions") ||
        task.name.startsWith("prepareLibraryDefinitions") ||
        task.name.startsWith("collectDependencies")
}.configureEach {
    dependsOn(syncAboutLibrariesMetadata)
}
val syncthingPreviousVersion = libs.versions.syncthing.previous.version.get()
val syncthingPreviousCommit = libs.versions.syncthing.previous.commit.get()
val syncthingRcVersion = libs.versions.syncthing.rc.version.get()
val syncthingRcCommit = libs.versions.syncthing.rc.commit.get()
val androidAbis = listOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
val generatedSyncthingJniLibs = layout.buildDirectory.dir("generated/syncthing/jniLibs")
val generatedSyncthingPreviousJniLibs = layout.buildDirectory.dir("generated/syncthing/previous/jniLibs")
val generatedSyncthingPreviousSource = layout.buildDirectory.dir("generated/syncthing/previous/source")
val generatedSyncthingRcJniLibs = layout.buildDirectory.dir("generated/syncthing/rc/jniLibs")
val generatedSyncthingRcSource = layout.buildDirectory.dir("generated/syncthing/rc/source")
val buildSyncthingScript = layout.projectDirectory.file("build-syncthing.py")
val localProperties = Properties().apply {
    runCatching {
        rootProject.file("local.properties").reader(Charsets.UTF_8).use(::load)
    }
}
val keystorePath: String? = localProperties.getProperty("KEYSTORE_PATH")
val keystorePassword: String? = localProperties.getProperty("KEYSTORE_PASS")
val keyAliasName: String? = localProperties.getProperty("KEY_ALIAS")
val keyPasswordValue: String? = localProperties.getProperty("KEY_PASSWORD")

val hybridClassicalKeystorePath: String? = localProperties.getProperty("HYBRID_CLASSICAL_KEYSTORE_PATH")
val hybridClassicalKeystorePassword: String? = localProperties.getProperty("HYBRID_CLASSICAL_KEYSTORE_PASS")
val hybridClassicalKeyAlias: String? = localProperties.getProperty("HYBRID_CLASSICAL_KEY_ALIAS")
val hybridClassicalKeyPassword: String? = localProperties.getProperty("HYBRID_CLASSICAL_KEY_PASSWORD")

val hybridPqcKeystorePath: String? = localProperties.getProperty("HYBRID_PQC_KEYSTORE_PATH")
val hybridPqcKeystorePassword: String? = localProperties.getProperty("HYBRID_PQC_KEYSTORE_PASS")
val hybridPqcKeyAlias: String? = localProperties.getProperty("HYBRID_PQC_KEY_ALIAS")
val hybridPqcKeyPassword: String? = localProperties.getProperty("HYBRID_PQC_KEY_PASSWORD")

val apksignerJavaExecutable = localProperties.getProperty("APKSIGNER_JAVA_HOME")?.let { javaHome ->
    val javaBinary = if (System.getProperty("os.name").startsWith("Windows", ignoreCase = true)) "java.exe" else "java"
    file(javaHome).resolve("bin").resolve(javaBinary)
}

val hybridSigningSettings = buildMap {
    val settings = mapOf(
        "KEYSTORE_PATH" to keystorePath,
        "KEYSTORE_PASS" to keystorePassword,
        "KEY_ALIAS" to keyAliasName,
        "KEY_PASSWORD" to keyPasswordValue,
        "HYBRID_CLASSICAL_KEYSTORE_PATH" to hybridClassicalKeystorePath,
        "HYBRID_CLASSICAL_KEYSTORE_PASS" to hybridClassicalKeystorePassword,
        "HYBRID_CLASSICAL_KEY_ALIAS" to hybridClassicalKeyAlias,
        "HYBRID_CLASSICAL_KEY_PASSWORD" to hybridClassicalKeyPassword,
        "HYBRID_PQC_KEYSTORE_PATH" to hybridPqcKeystorePath,
        "HYBRID_PQC_KEYSTORE_PASS" to hybridPqcKeystorePassword,
        "HYBRID_PQC_KEY_ALIAS" to hybridPqcKeyAlias,
        "HYBRID_PQC_KEY_PASSWORD" to hybridPqcKeyPassword,
    )
    for ((name, value) in settings) {
        if (!value.isNullOrBlank()) {
            put(name, if (name.endsWith("KEYSTORE_PATH")) file(value).absolutePath else value)
        }
    }
}

android {
    namespace = "moe.https.syncthing"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }
    ndkVersion = libs.versions.ndk.get()

    defaultConfig {
        applicationId = "moe.https.syncthing"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        minSdk = 25
        targetSdk = 37
        versionCode = getGitVersionCode()
        versionName = syncthingVersion
        buildConfigField("String", "SYNCTHING_VERSION", "\"$syncthingVersion\"")
        buildConfigField("String", "SYNCTHING_COMMIT", "\"$syncthingCommit\"")
        buildConfigField("boolean", "HAS_SYNCTHING_PREVIOUS_STABLE", "false")
        buildConfigField("String", "SYNCTHING_PREVIOUS_VERSION", "\"\"")
        buildConfigField("String", "SYNCTHING_PREVIOUS_COMMIT", "\"\"")
        buildConfigField("boolean", "HAS_SYNCTHING_RC", "false")
        buildConfigField("String", "SYNCTHING_RC_VERSION", "\"\"")
        buildConfigField("String", "SYNCTHING_RC_COMMIT", "\"\"")

        ndk {
            //noinspection ChromeOsAbiSupport
            abiFilters += androidAbis
        }
    }

    splits {
        abi {
            isEnable = true
            reset()
            include(*androidAbis.toTypedArray())
            isUniversalApk = true
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        jniLibs.useLegacyPackaging = true
    }

    lint {
        disable += "ExpiredTargetSdkVersion"
    }

    if (keystorePath != null) {
        signingConfigs {
            create("shared") {
                storeFile = file(keystorePath)
                storePassword = keystorePassword
                keyAlias = keyAliasName
                keyPassword = keyPasswordValue
                enableV3Signing = true
                enableV4Signing = true
            }
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true

            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )

            signingConfig = signingConfigs.getByName(if (keystorePath != null) "shared" else "debug")
        }
        getByName("debug") {
            if (keystorePath != null) {
                signingConfig = signingConfigs.getByName("shared")
            }
        }
        create("releaseStable") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
            buildConfigField("boolean", "HAS_SYNCTHING_PREVIOUS_STABLE", "true")
            buildConfigField("String", "SYNCTHING_PREVIOUS_VERSION", "\"$syncthingPreviousVersion\"")
            buildConfigField("String", "SYNCTHING_PREVIOUS_COMMIT", "\"$syncthingPreviousCommit\"")
        }
        create("releaseBeta") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
            buildConfigField("boolean", "HAS_SYNCTHING_RC", "true")
            buildConfigField("String", "SYNCTHING_RC_VERSION", "\"$syncthingRcVersion\"")
            buildConfigField("String", "SYNCTHING_RC_COMMIT", "\"$syncthingRcCommit\"")
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_21)
    }
}

dependencies {
    coreLibraryDesugaring(libs.desugar.jdk.libs)
    implementation(project(":shared"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.ui)
    implementation(libs.bcrypt)
    implementation(libs.zxing.android.embedded)
    implementation(libs.zip4j)
    implementation(libs.nanohttpd)
    debugImplementation(libs.ui.tooling)
    testImplementation(kotlin("test-junit", libs.versions.kotlin.get()))
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.junit)
}

val syncthingSource = rootProject.layout.projectDirectory.dir("third_party/syncthing")
val configuredPython = providers.gradleProperty("syncthing.pythonExecutable")
    .orElse(providers.environmentVariable("PYTHON"))
    .orNull
val inheritedPath = providers.environmentVariable("PATH").orNull.orEmpty()
val pythonExecutable = sequenceOf(configuredPython)
    .filterNotNull()
    .plus(
        inheritedPath.split(File.pathSeparatorChar)
            .asSequence()
            .filter(String::isNotBlank)
            .flatMap { directory ->
                sequenceOf("python3", "python", "python.exe")
                    .map { executable -> File(directory, executable) }
            }
            .filter(File::isFile)
            .map(File::getAbsolutePath),
    )
    .plus(
        sequenceOf(
            "/usr/bin/python3",
            "/opt/homebrew/bin/python3",
            "/usr/local/bin/python3",
        ).filter { candidate -> File(candidate).isFile },
    )
    .firstOrNull()
    ?: "python3"

val buildBuiltInSyncthing = tasks.register<BuildBuiltInSyncthingTask>("buildBuiltInSyncthing") {
    group = "build"
    description = "Compile Syncthing Core"
    jniLibsDirectory.set(generatedSyncthingJniLibs)
    inputs.file(buildSyncthingScript)
    inputs.dir(syncthingSource)
    inputs.property("syncthingVersion", syncthingVersion)
    inputs.property("syncthingCommit", syncthingCommit)
    inputs.property("ndkVersion", libs.versions.ndk)
    inputs.property("goVersion", golangToolchain)
    inputs.property("minSdk", 25)
    inputs.property("androidAbis", androidAbis)
    workingDir(rootProject.layout.projectDirectory)
    environment("PYTHONDONTWRITEBYTECODE", "1")
    environment("PYTHONUNBUFFERED", "1")
    commandLine(
        pythonExecutable,
        buildSyncthingScript.asFile.absolutePath,
        "--project-dir", rootProject.layout.projectDirectory.asFile.absolutePath,
        "--source-dir", syncthingSource.asFile.absolutePath,
        "--output-dir", jniLibsDirectory.get().asFile.absolutePath,
    )
}

val buildBuiltInSyncthingPreviousStable = tasks.register<BuildBuiltInSyncthingTask>("buildBuiltInSyncthingPreviousStable") {
    group = "build"
    description = "Compile the previous bundled Syncthing stable Core"
    // Share the Go installation prepared by the current stable build.
    dependsOn(buildBuiltInSyncthing)
    jniLibsDirectory.set(generatedSyncthingPreviousJniLibs)
    inputs.file(buildSyncthingScript)
    inputs.property("syncthingVersion", syncthingPreviousVersion)
    inputs.property("syncthingCommit", syncthingPreviousCommit)
    inputs.property("ndkVersion", libs.versions.ndk)
    inputs.property("goVersion", golangToolchain)
    inputs.property("minSdk", 25)
    inputs.property("androidAbis", androidAbis)
    workingDir(rootProject.layout.projectDirectory)
    environment("PYTHONDONTWRITEBYTECODE", "1")
    environment("PYTHONUNBUFFERED", "1")
    commandLine(
        pythonExecutable,
        buildSyncthingScript.asFile.absolutePath,
        "--project-dir", rootProject.layout.projectDirectory.asFile.absolutePath,
        "--source-dir", generatedSyncthingPreviousSource.get().asFile.absolutePath,
        "--output-dir", jniLibsDirectory.get().asFile.absolutePath,
        "--channel", "previous-stable",
    )
}

val buildBuiltInSyncthingRc = tasks.register<BuildBuiltInSyncthingTask>("buildBuiltInSyncthingRc") {
    group = "build"
    description = "Compile the bundled Syncthing RC Core"
    // Both builds share the Go installation; prepare it once before the RC build.
    dependsOn(buildBuiltInSyncthing)
    jniLibsDirectory.set(generatedSyncthingRcJniLibs)
    inputs.file(buildSyncthingScript)
    inputs.property("syncthingVersion", syncthingRcVersion)
    inputs.property("syncthingCommit", syncthingRcCommit)
    inputs.property("ndkVersion", libs.versions.ndk)
    inputs.property("goVersion", golangToolchain)
    inputs.property("minSdk", 25)
    inputs.property("androidAbis", androidAbis)
    workingDir(rootProject.layout.projectDirectory)
    environment("PYTHONDONTWRITEBYTECODE", "1")
    environment("PYTHONUNBUFFERED", "1")
    commandLine(
        pythonExecutable,
        buildSyncthingScript.asFile.absolutePath,
        "--project-dir", rootProject.layout.projectDirectory.asFile.absolutePath,
        "--source-dir", generatedSyncthingRcSource.get().asFile.absolutePath,
        "--output-dir", jniLibsDirectory.get().asFile.absolutePath,
        "--channel", "rc",
    )
}

androidComponents {
    onVariants { variant ->
        variant.sources.jniLibs?.addGeneratedSourceDirectory(
            buildBuiltInSyncthing,
            BuildBuiltInSyncthingTask::jniLibsDirectory,
        )
        if (variant.buildType == "releaseStable") {
            variant.sources.jniLibs?.addGeneratedSourceDirectory(
                buildBuiltInSyncthingPreviousStable,
                BuildBuiltInSyncthingTask::jniLibsDirectory,
            )
        }
        if (variant.buildType == "releaseBeta") {
            variant.sources.jniLibs?.addGeneratedSourceDirectory(
                buildBuiltInSyncthingRc,
                BuildBuiltInSyncthingTask::jniLibsDirectory,
            )
            variant.outputs.forEach { output ->
                output.versionName.set(syncthingRcVersion)
            }
        }
        if (variant.buildType in setOf("release", "releaseStable", "releaseBeta")) {
            // TODO: AGP 原生支持 v3.2 混合签名后，将签名者、签名沿袭和 API 37 生效门槛
            // 迁入 AGP 的发布签名流程，确认所有 APK 输出均满足现有签名验证要求后移除此转换任务。
            val signHybridApks = tasks.register<SignHybridApks>("sign${variant.name.replaceFirstChar { it.uppercaseChar() }}HybridApks") {
                signingSettings.set(hybridSigningSettings)
                allowLegacySigningRollback.set(variant.buildType == "releaseBeta")
                apksigner.set(sdkComponents.sdkDirectory.map { it.file("build-tools/37.0.0/lib/apksigner.jar") })
                apksignerJava.fileValue(apksignerJavaExecutable)
            }
            val transformationRequest = variant.artifacts.use(signHybridApks)
                .wiredWithDirectories(SignHybridApks::inputApks, SignHybridApks::outputApks)
                .toTransformMany(SingleArtifact.APK)
            signHybridApks.configure { transformation.set(transformationRequest) }

            variant.outputs.forEach { output ->
                val abi = output.filters
                    .firstOrNull { it.filterType == FilterConfiguration.FilterType.ABI }
                    ?.identifier
                    ?: "universal"
                (output as? VariantOutputImpl)?.outputFileName?.set(
                    output.versionName.zip(output.versionCode) { versionName, versionCode ->
                        "SyncthingMP_android_${abi}_${versionName}_${versionCode}.apk"
                    },
                )
            }
        }
    }
}
