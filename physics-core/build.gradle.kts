plugins {
    kotlin("jvm")
    `maven-publish`
}

group = property("mod_group").toString()
version = property("mod_version").toString()

kotlin {
    jvmToolchain(21)
}

dependencies {
    // KMath: field types' metrics are its expressions (MST), compiled at runtime (bundled with the mod).
    api("space.kscience:kmath-core:0.6.0")
    // (Its contiguous memory blocks: the field's sources laid out as the GPU reads them, written in place.)
    api("space.kscience:kmath-memory:0.6.0")
    // ASM (compiled field programs as JVM classes): the game ships it.
    compileOnly("org.ow2.asm:asm:9.7.1")
    testImplementation("org.ow2.asm:asm:9.7.1")
    // Coroutines (batch traces in parallel): KotlinLangForge ships them in the game.
    compileOnly("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
    // (Its own expression compiler and symbolic derivatives: the references the field compiler is tested against.)
    testImplementation("space.kscience:kmath-ast:0.6.0")
    testImplementation("space.kscience:kmath-kotlingrad:0.6.0")
    testImplementation(kotlin("test"))
    testImplementation("org.junit.jupiter:junit-jupiter:5.13.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

java.withSourcesJar()

// (For maven.kernelpanicsoft.net: publishMaven, in the root build file.)
publishing {
    publications {
        create<MavenPublication>("maven") {
            from(components["java"])
        }
    }
}

// Loaded as a nested library in production; GAMELIBRARY puts it in the layer mods can see.
tasks.jar {
    manifest.attributes(
        "FMLModType" to "GAMELIBRARY",
        "Automatic-Module-Name" to "net.kernelpanicsoft.astronautics.physics",
    )
}

tasks.test {
    useJUnitPlatform()
    // (The CPU light tables hold every texel's crossings for every shell: more than the default heap.)
    maxHeapSize = "4g"
    // (Classes and their tests side by side, on as many threads as there are cores for the run.)
    systemProperty("junit.jupiter.execution.parallel.enabled", "true")
    systemProperty("junit.jupiter.execution.parallel.mode.default", "concurrent")
}
