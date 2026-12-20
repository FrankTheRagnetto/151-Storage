// Le regole di 151 Storage comuni al telefono e al PC: un pezzo solo, così le due app non si separano.
plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("com.android.library")
}

kotlin {
    androidTarget {
        compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    }
    jvm {
        compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    }
    compilerOptions { freeCompilerArgs.add("-Xexpect-actual-classes") }
    sourceSets {
        commonMain.dependencies {
            implementation("com.squareup.okhttp3:okhttp:4.12.0")
            implementation("com.github.mwiede:jsch:0.2.21")
            // il lettore XML del WebDAV: sul telefono è dentro Android, sul PC lo porta kxml2
            compileOnly("xmlpull:xmlpull:1.1.3.1")
            compileOnly("org.json:json:20231013") // sul telefono è dentro Android, sul PC in jvmMain
        }
        jvmMain.dependencies {
            implementation("org.json:json:20231013")
            implementation("net.sf.kxml:kxml2:2.3.0")
            // le date dentro le foto (sul telefono: ExifInterface)
            implementation("com.drewnoakes:metadata-extractor:2.19.0")
        }
        jvmTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}

android {
    namespace = "com.the151universe.storage.core"
    compileSdk = 36
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// prove in una casa ermetica: il cestino del sistema (gio trash) e i dati del Sorter mai quelli veri del PC
tasks.withType<Test>().configureEach {
    val casa = layout.buildDirectory.dir("casa-prove").get().asFile
    doFirst { casa.deleteRecursively(); casa.mkdirs() }
    environment("XDG_DATA_HOME", "${casa}/data")
    environment("XDG_CONFIG_HOME", "${casa}/config")
    environment("XDG_CACHE_HOME", "${casa}/cache")
    systemProperty("casa.prove", casa.path)
    // le «leggi» (UnaLeggeTest, Sj8zSitiTest, Crn8Test…) leggono il sorgente di telefono e PC: un cambio là
    // rifà le prove (prima Gradle le dava per già fatte e un ritocco del telefono non passava mai dalle leggi)
    inputs.dir(rootProject.file("app/src/main/java")).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("sorgenteTelefono")
    inputs.dir(rootProject.file("desktop/src/main/kotlin")).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("sorgentePc")
}
