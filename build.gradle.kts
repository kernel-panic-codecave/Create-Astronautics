import net.kernelpanicsoft.archie.plugin.bundleRuntimeLibrary
import java.util.Properties
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
plugins {
    id("dev.architectury.loom") version "1.17.493"
    kotlin("jvm") version "2.4.20"
    kotlin("plugin.serialization") version "2.4.20"
    // Archie's build plugin: stamps Archie's library deps as FML game libraries so the dev runtime loads them
    id("net.kernelpanicsoft.archie.archie-plugin") version "1.0.9-SNAPSHOT"
    `maven-publish`
}

group   = property("mod_group").toString()
version = property("mod_version").toString()
base.archivesName = "astronautics-neoforge"

val modId = property("mod_id").toString()
val mcVersion = property("minecraft_version").toString()

loom {
    neoForge {}

    // Reuse Loom's implicit "main" mod group: a second group sharing build/resources/main
    // makes FML pick "main", whose classpath lacks build/classes/kotlin/main.
    // physics-core is added to the same group so its classes live in our mod's module in dev;
    // the plain classpath isn't visible to FML's game layer.
    mods {
        maybeCreate("main").apply {
            sourceSet(sourceSets.main.get())
            sourceSet("main", project(":physics-core"))
        }
    }

    runs {
        named("client")
        named("server")
        // Archie GameTest runs: `./gradlew runGametest` (server suite, exits with the result).
        create("gametest") {
            server()
            name("Minecraft GameTest")
            property("neoforge.enableGameTest", "true")
            property("neoforge.gameTestServer", "true")
            property("archie.gametest.side", "server")
            property("archie.gametest", "true")
            property("archie.gametest.modid", modId)
            // Only ours: other mods on the dev runtime ship gametests whose structures aren't here.
            property("neoforge.enabledGameTestNamespaces", modId)
            // (Switches passed on from Gradle's own, every astronautics.* one: `./gradlew runGametest -Dastronautics.compiledPhysics=false`.)
            System.getProperties().stringPropertyNames().filter { it.startsWith("astronautics.") }.forEach { property(it, System.getProperty(it)) }
        }
        create("gametestClient") {
            client()
            name("Minecraft GameTest Client")
            property("neoforge.enableGameTest", "true")
            property("archie.gametest.side", "client")
            // (Lens switches passed on from Gradle's own, every astronautics.* one:
            // `./gradlew runGametestClient -Dastronautics.imageStage=true`.)
            System.getProperties().stringPropertyNames().filter { it.startsWith("astronautics.") }.forEach { property(it, System.getProperty(it)) }
            // (RenderDoc preloaded, for frame captures from the tests: `-Dastronautics.renderdoc`, after
            // `./gradlew downloadRenderDoc extractRenderDoc`; captured with RenderDoc's own key, F12.)
            if (System.getProperty("astronautics.renderdoc") != null) {
                val renderDoc = file("build/renderdoc").listFiles()?.firstOrNull { it.name.startsWith("renderdoc_") }
                    ?: throw GradleException("RenderDoc not found under build/renderdoc: run downloadRenderDoc extractRenderDoc first")
                // (By name, found on the library path: LD_PRELOAD splits on spaces, and this project's path has one.)
                environmentVariable("LD_LIBRARY_PATH", renderDoc.resolve("lib").absolutePath + (System.getenv("LD_LIBRARY_PATH")?.let { ":$it" } ?: ""))
                environmentVariable("LD_PRELOAD", "librenderdoc.so")
            }
            property("archie.gametest", "true")
            property("archie.gametest.modid", modId)
            property("neoforge.enabledGameTestNamespaces", modId)
        }
        // Archie datagen: `./gradlew runDatagen` writes src/main/generated (the language file: AstronauticsLang
        // and the Ponder scenes' text). AstronauticsDatagen.
        create("datagen") {
            data()
            name("Minecraft Datagen")
            property("archie.datagen", "true")
            property("archie.datagen.client", "true")
            property("archie.datagen.server", "true")
            programArgs("--all", "--mod", modId)
            programArgs("--output", file("src/main/generated").absolutePath)
            programArgs("--existing", file("src/main/resources").absolutePath)
        }
        forEach { config ->
            config.ideConfigGenerated(true)
        }
    }
}

repositories {
    // (Immersive Portals: Aeronautics' jar without its empty fabric.mod.json, made below: a module there, so it can be
    // bundled as one.)
    flatDir { dirs(layout.buildDirectory.dir("immersive-portals")) }
    mavenCentral()
    google() // AndroidX libraries under Archie's Compose runtime
    exclusiveContent { // Archie snapshots are published to mavenLocal from ~/IdeaProjects/Archie
        forRepositories(
            mavenLocal(),
            maven("https://maven.kernelpanicsoft.net/releases") { name = "KernelPanic Releases" },
            maven("https://maven.kernelpanicsoft.net/snapshots") { name = "KernelPanic Snapshots" },
        )
        filter { includeGroup("net.kernelpanicsoft.archie") }
    }
    maven("https://maven.architectury.dev/")      { name = "Architectury" }
    maven("https://maven.neoforged.net/releases") { name = "NeoForged" }
    maven("https://maven.parchmentmc.org")        { name = "Parchment" }
    maven("https://libraries.minecraft.net/")     { name = "Minecraft" }
    maven("https://maven.createmod.net")          { name = "Create" }
    maven("https://maven.tterrag.com")            { name = "Tterrag" }
    maven("https://maven.ithundxr.dev/releases")  { name = "IThundXr" }
    maven("https://maven.ithundxr.dev/snapshots") { name = "IThundXr Snapshots (Registrate)" }
    maven("https://maven.ithundxr.dev/hidden")    { name = "IThundXr Hidden" }
    maven("https://maven.ithundxr.dev/mirror")    { name = "IThundXr Mirror" }
    maven("https://maven.blamejared.com")         { name = "BlameJared (Veil)" }
    maven("https://maven.shedaniel.me")           { name = "Shedaniel (Cloth Config)" }
    maven("https://maven.teamresourceful.com/repository/maven-public") { name = "Resourceful (Common Storage Lib)" }
    maven("https://repo.nyon.dev/releases")       { name = "Nyon" }
    exclusiveContent {
        forRepository { maven("https://maven.ryanhcode.dev/releases") { name = "RyanHCode (Sable)" } }
        filter {
            includeGroup("dev.ryanhcode.sable")
            includeGroup("dev.ryanhcode.sable-companion")
            includeGroup("dev.simulated_team.simulated")
            includeGroup("dev.eriksonn.aeronautics")
            includeGroup("dev.ryanhcode.offroad")
        }
    }
    exclusiveContent {
        forRepository { maven("https://cursemaven.com") { name = "CurseMaven" } }
        filter { includeGroup("curse.maven") }
    }
    exclusiveContent {
        forRepository { maven("https://maven.caffeinemc.net/releases") { name = "CaffeineMC (Sodium)" } }
        filter { includeGroup("net.caffeinemc") }
    }
    exclusiveContent {
        forRepository { maven("https://api.modrinth.com/maven") { name = "Modrinth" } }
        filter { includeGroup("maven.modrinth") }
    }
}

// (Immersive Portals' jar as published, before the copy Loom reads: below.)
val immersivePortalsRaw: Configuration by configurations.creating { isTransitive = false }
// (LWJGL's LMDB natives, every platform's: unpacked into our jar, natives/, where VoxyStore loads them from.)
val lmdbNatives: Configuration by configurations.creating { isTransitive = false }

dependencies {
    "minecraft"("com.mojang:minecraft:$mcVersion")
    "mappings"(loom.layered {
        officialMojangMappings()
        parchment("org.parchmentmc.data:parchment-$mcVersion:${property("parchment_version")}@zip")
    })
    "neoForge"("net.neoforged:neoforge:${property("neoforge_version")}")

    implementation("dev.nyon:KotlinLangForge:${property("klf_version")}+neoforge")
    // Provided at runtime by KotlinLangForge (jar-in-jar); needed to compile @Serializable packets/attachments
    compileOnly("org.jetbrains.kotlinx:kotlinx-serialization-core:1.11.0")

    // Archie: config, networking, saved state. Transitive on purpose: Loom's remap drops its
    // jar-in-jar metadata, so its libraries (patched by archie-plugin) must come in as dependencies.
    // Brings Architectury API, Cloth Config and Common Storage Lib along.
    modImplementation("net.kernelpanicsoft.archie:archie-core-neoforge:${property("archie_version")}") {
        exclude(group = "dev.nyon", module = "KotlinLangForge")
        exclude(group = "org.junit.jupiter")
    }

    // Archie's GameTest harness: dev-time only, referenced only behind AGameTestPlatform.isGameTest
    modCompileOnly("net.kernelpanicsoft.archie:archie-core-gametest-neoforge:${property("archie_version")}") { isTransitive = false }
    modLocalRuntime("net.kernelpanicsoft.archie:archie-core-gametest-neoforge:${property("archie_version")}") { isTransitive = false }

    // Archie's datagen: dev-time only, referenced only behind ADataGeneratorPlatform.isDataGen (AstronauticsDatagen)
    modCompileOnly("net.kernelpanicsoft.archie:archie-core-datagen-neoforge:${property("archie_version")}") { isTransitive = false }
    modLocalRuntime("net.kernelpanicsoft.archie:archie-core-datagen-neoforge:${property("archie_version")}") { isTransitive = false }

    // Pure-Kotlin relativity math, shipped inside our jar
    implementation(project(":physics-core"))
    include(project(":physics-core"))
    // KMath, which physics-core's field types are written in (their metrics as its expressions, compiled at runtime):
    // bundled as game libraries (Archie's bundleRuntimeLibrary: jar-in-jar, and in the game layer in dev, where
    // KotlinLangForge's Kotlin stdlib is).
    bundleRuntimeLibrary("space.kscience:kmath-core-jvm:0.6.0") { isTransitive = false }
    bundleRuntimeLibrary("space.kscience:attributes-kt-jvm:0.4.0") { isTransitive = false }
    bundleRuntimeLibrary("space.kscience:kmath-memory-jvm:0.6.0") { isTransitive = false }
    // The voxel LOD store, our own format (LodStore): LMDB through LWJGL (Minecraft's own LWJGL version; BSD-3, and
    // LMDB's OpenLDAP licence), zstd in pure Java (aircompressor, Apache-2.0).
    bundleRuntimeLibrary("org.lwjgl:lwjgl-lmdb:3.3.3") { isTransitive = false }
    for (platform in listOf("linux", "linux-arm64", "windows", "windows-arm64", "macos", "macos-arm64"))
        lmdbNatives("org.lwjgl:lwjgl-lmdb:3.3.3:natives-$platform")
    bundleRuntimeLibrary("io.airlift:aircompressor:0.27") { isTransitive = false }

    // Create
    modImplementation("com.simibubi.create:create-$mcVersion:${property("create_version")}:slim") { isTransitive = false }
    modImplementation("net.createmod.ponder:ponder-neoforge:${property("ponder_version")}+mc$mcVersion")
    modCompileOnly("dev.engine-room.flywheel:flywheel-neoforge-api-$mcVersion:${property("flywheel_version")}")
    modRuntimeOnly("dev.engine-room.flywheel:flywheel-neoforge-$mcVersion:${property("flywheel_version")}")
    modImplementation("com.tterrag.registrate:Registrate:${property("registrate_version")}")

    // Sable physics + Veil rendering
    // Non-transitive because Sable's runtime POM pulls the full Create jar alongside our slim one;
    // its real runtime deps are listed explicitly instead.
    modImplementation("dev.ryanhcode.sable:sable-neoforge-$mcVersion:${property("sable_version")}") { isTransitive = false }
    modImplementation("dev.ryanhcode.sable-companion:sable-companion-common-$mcVersion:${property("sable_companion_version")}") { isTransitive = false }
    modRuntimeOnly("dev.ryanhcode.sable:sable-sable_rapier-$mcVersion:${property("sable_version")}") { isTransitive = false }
    modImplementation("foundry.veil:veil-neoforge-$mcVersion:${property("veil_version")}") { isTransitive = false }
    // Immersive Portals: Aeronautics (replaces Immersive Portals: its API, with Create's and Sable's things working
    // through portals; ships straddle them on Sable 2.0.6): several client levels, seamless crossing, planar portals. Its
    // jar carries an empty fabric.mod.json, which Loom can't read: a copy without it.
    // (From CurseForge: the version, and its file there.)
    val immersivePortalsVersion = "2.10.5"
    immersivePortalsRaw("curse.maven:immersive-portals-aeronautics-1735987:10139182")
    val immersivePortals = layout.buildDirectory.file("immersive-portals/immersive_portals_revamped-$immersivePortalsVersion.jar").get().asFile
    if (!immersivePortals.exists()) {
        immersivePortals.parentFile.mkdirs()
        ZipFile(immersivePortalsRaw.singleFile).use { jar ->
            ZipOutputStream(immersivePortals.outputStream()).use { out ->
                for (entry in jar.entries()) {
                    if (entry.name == "fabric.mod.json") continue
                    out.putNextEntry(ZipEntry(entry.name))
                    jar.getInputStream(entry).use { it.copyTo(out) }
                    out.closeEntry()
                }
            }
        }
    }
    // Bundled (jar-in-jar, Archie's bundleMod: include + modApi): the version our patches are written against (our
    // mixins into it, compat/ip_aeronautics; tools/ipa-rapier-f64 builds its physics library from its tag). PolyForm
    // Shield 1.0.0, parts Apache-2.0: its LICENSE and NOTICE travel inside its jar.
    // (Not bundleMod: its modApi would put this in our published pom, where a file of ours has no group and can't be
    // fetched. Whoever builds against us adds Immersive Portals: Aeronautics themselves.)
    include(":immersive_portals_revamped:$immersivePortalsVersion")
    modCompileOnly(":immersive_portals_revamped:$immersivePortalsVersion")
    modLocalRuntime(":immersive_portals_revamped:$immersivePortalsVersion")
    // Sodium and Iris, to compile our hooks into them against (QuadSubdivision on Sodium's chunk meshing; Iris's shader
    // packs); the hooks apply only when they're loaded (CompatMixinPlugin).
    modCompileOnly("net.caffeinemc:sodium-neoforge-mod:0.8.13+mc$mcVersion") { isTransitive = false }
    modCompileOnly("maven.modrinth:iris:1.8.14-beta.1+$mcVersion-neoforge") { isTransitive = false }
    "forgeRuntimeLibrary"("gg.moonflower:molang-compiler:${property("veil_molang_version")}")
    compileOnly("gg.moonflower:molang-compiler:${property("veil_molang_version")}") // (the lens resolution setting reaches Veil's post pipelines as a Molang query)
    "forgeRuntimeLibrary"("io.github.ocelot:glsl-processor:${property("veil_glsl_processor_version")}")
    compileOnly("io.github.ocelot:glsl-processor:${property("veil_glsl_processor_version")}") // (the lens's Veil shader processor works on its trees)

    // Simulated + Aeronautics as individual jars: Loom's remap of the Modrinth "bundled" jar drops
    // META-INF/jarjar/metadata.json, so its nested mods never load. Non-transitive because their
    // POMs list optional integrations (JEI, Curios, CC: Tweaked, compasses) as hard deps.
    modImplementation("dev.simulated_team.simulated:simulated-neoforge-$mcVersion:${property("simulated_version")}") { isTransitive = false }
    modRuntimeOnly("dev.eriksonn.aeronautics:aeronautics-neoforge-$mcVersion:${property("simulated_version")}") { isTransitive = false }
    // (Its wheels, for what's run here alone: the car the trips' tests drive.)
    modLocalRuntime("dev.ryanhcode.offroad:offroad-neoforge-$mcVersion:${property("simulated_version")}") { isTransitive = false }

}

// Dev-only worldgen runs (nothing shipped): -PwithTectonic, -PwithTerralith add those, as whoever plays with them has them
// (a planet's noise is theirs, redirected: PlanetNoise), through Loom's runtime classpath: their library's mixins name
// Minecraft's lambdas, which only a remapped jar has as they are here. (Its own library's listed: Loom's remap drops
// what's nested in a jar.)
val withTectonic = providers.gradleProperty("withTectonic").map { it != "false" }.getOrElse(false)
val withTerralith = providers.gradleProperty("withTerralith").map { it != "false" }.getOrElse(false)
dependencies {
    if (withTectonic || withTerralith) {
        modLocalRuntime("maven.modrinth:lithostitched:1.8.1-neoforge-21.1") { isTransitive = false }
        modLocalRuntime("maven.modrinth:apollib:1.2.0-neoforge-21.1") { isTransitive = false }
        "forgeRuntimeLibrary"("de.marhali:json5-java:3.0.0") { isTransitive = false }
    }
    if (withTectonic) modLocalRuntime("maven.modrinth:tectonic:3.0.28-neoforge-21.1") { isTransitive = false }
    // (By its version's id: its number, 2.6.2, is its Fabric version's too.)
    if (withTerralith) modLocalRuntime("maven.modrinth:terralith:IY93YaEe") { isTransitive = false }
}

// Dev-only compatibility runs (nothing shipped): -PwithSodium adds Sodium (its own chunk renderer and shaders),
// -PwithIris adds Sodium and Iris (shader packs, from run/shaderpacks). Copied into run/mods, where Sodium's own
// locator loads the real mod nested in its jar: through Loom's runtime classpath (Modrinth's jar, or the maven dev
// artifacts with Forgified Fabric API) its API and mod end up in different layers and the game won't start.
// -PwithDH adds Distant Horizons (its LOD terrain past the render distance, drawn by its own renderer); -PwithVoxy adds
// Voxy through Roxy (Roxy loads the Fabric-only Voxy jar on NeoForge; it needs Sodium and Forgified Fabric API, and
// Voxy 0.2.16-beta, the version Roxy is verified with).
val compatMods: Configuration = configurations.create("compatMods") { isTransitive = false }
val withIris = providers.gradleProperty("withIris").isPresent
val withVoxy = providers.gradleProperty("withVoxy").isPresent
val withDH = providers.gradleProperty("withDH").isPresent
val withSodium = withIris || withVoxy || providers.gradleProperty("withSodium").isPresent
dependencies {
    if (withSodium) compatMods("maven.modrinth:sodium:mc$mcVersion-0.8.13-neoforge")
    if (withIris) compatMods("maven.modrinth:iris:1.8.14-beta.1+$mcVersion-neoforge")
    // (Flywheel under a shader pack: without it, it turns itself off there.)
    if (withIris) compatMods("maven.modrinth:colorwheel:1.3.3+mc$mcVersion")
    if (withDH) compatMods("maven.modrinth:distanthorizons:3.3.3-$mcVersion")
    if (withVoxy) {
        compatMods("maven.modrinth:roxy:0.4.1-neoforge+mc$mcVersion")
        compatMods("maven.modrinth:voxy:0.2.16-beta")
        compatMods("maven.modrinth:forgified-fabric-api:0.116.14+2.3.0+$mcVersion")
    }
}
val syncCompatMods by tasks.registering {
    description = "Puts the -PwithSodium / -PwithIris / -PwithDH / -PwithVoxy mods in run/mods (as compat-*.jar), or takes them out."
    val files = compatMods
    val mods = layout.projectDirectory.dir("run/mods").asFile
    inputs.files(files)
    doLast {
        mods.mkdirs()
        mods.listFiles { file -> file.name.startsWith("compat-") }?.forEach { it.delete() }
        for (file in files) file.copyTo(mods.resolve("compat-" + file.name))
    }
}
tasks.matching { it.name.startsWith("run") }.configureEach { dependsOn(syncCompatMods) }


kotlin {
    jvmToolchain(21)
}

val modProps = mapOf(
    "mod_id" to modId,
    "mod_name" to property("mod_name").toString(),
    "mod_version" to version.toString(),
    "mod_authors" to property("mod_authors").toString(),
    "mod_license" to property("mod_license").toString(),
    "neoforge_version" to property("neoforge_version").toString(),
)

tasks.processResources {
    val props = modProps
    inputs.properties(props)
    filesMatching("META-INF/neoforge.mods.toml") { expand(props) }
}

// Compiles our Veil shaders offline (needs glslangValidator on PATH; skipped otherwise).
val checkShaders by tasks.registering(Exec::class) {
    group = "verification"
    description = "Compiles Veil shaders with glslangValidator and flags patterns Veil mangles."
    val validatorPresent = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        .any { File(it, "glslangValidator").canExecute() }
    onlyIf("glslangValidator is on PATH") { validatorPresent }
    inputs.dir("src/main/resources/assets/astronautics/pinwheel/shaders")
    commandLine("tools/check-shaders.sh")
}
tasks.check { dependsOn(checkShaders) }

// Datagen's output (AstronauticsDatagen): the language file, generated from src/main/lang and the Ponder scenes.
sourceSets.main.get().resources.srcDir("src/main/generated")

// LMDB's natives in our jar (one jar's worth for every platform: JarJar keeps one jar per artifact, whatever its
// classifier, so they can't come as jars of their own).
tasks.named<ProcessResources>("processResources") {
    from({ lmdbNatives.map { zipTree(it) } }) {
        // (<os>/<arch>/org/lwjgl/lmdb/<library> in theirs: natives/lmdb/<os>/<arch>/<library> in ours.)
        include("*/*/org/lwjgl/lmdb/*")
        exclude("META-INF/**", "**/*.sha1", "**/*.git")
        eachFile { val parts = relativePath.segments; relativePath = RelativePath(true, "natives", "lmdb", parts[0], parts[1], parts.last()) }
        includeEmptyDirs = false
    }
}

// The code only: the sounds and natives are in the jar itself, and the maven holds about 1 GB in all.
java.withSourcesJar()
tasks.named<Jar>("sourcesJar") { exclude("assets/**", "natives/**") }

// Publishing, as Archie does it: a publication for each module, and publishMaven to send them to
// maven.kernelpanicsoft.net.
publishing {
    publications {
        create<MavenPublication>("maven") {
            artifactId = base.archivesName.get()
            from(components["java"])
        }
    }
}

// (Not committed: local.properties can hold maven_repo_dir; MAVEN_REPO_DIR does as well.)
val mavenRepoDir = Properties().apply {
    rootDir.resolve("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}.getProperty("maven_repo_dir") ?: System.getenv("MAVEN_REPO_DIR") ?: "../maven"

// The f64 physics natives aren't in git (tools/ipa-rapier-f64/build.sh --all makes them): without them the jar builds
// all the same, and ships far out freeze. Never publish one like that.
val checkPhysicsNatives by tasks.registering {
    val natives = layout.projectDirectory.dir("src/main/resources/natives/ipa_rapier_f64").asFile
    val expected = listOf("linux.so", "macos.dylib", "windows.dll").flatMap { listOf("ipa_rapier_x86_64_$it", "ipa_rapier_aarch64_$it") }
    doLast {
        val missing = expected.filterNot { natives.resolve(it).exists() }
        if (missing.isNotEmpty()) throw GradleException("Not in $natives: $missing. Run tools/ipa-rapier-f64/build.sh --all first.")
    }
}

// maven.kernelpanicsoft.net is a git repository served by GitHub Pages: its own publish.sh copies the files into a
// checkout of it, commits and pushes.
tasks.register<Exec>("publishMaven") {
    group = "publishing"
    description = "Publishes the mod and physics-core to maven.kernelpanicsoft.net, and nothing anywhere else."
    dependsOn(checkPhysicsNatives, "publishToMavenLocal", ":physics-core:publishToMavenLocal")
    workingDir = rootDir.resolve(mavenRepoDir)
    environment("MAVEN_LOCAL", File(repositories.mavenLocal().url).path)
    val groupPath = project.group.toString().replace('.', '/')
    commandLine("./publish.sh", "--push", "$groupPath/${base.archivesName.get()}/$version", "$groupPath/physics-core/$version")
}
