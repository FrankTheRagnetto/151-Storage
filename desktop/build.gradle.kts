// 151 Storage sul PC: la gemella dell'app del telefono, sulle stesse regole (core).
plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
}

kotlin { jvmToolchain(21) }

// caratteri e icone presi dal telefono, non copiati: un posto solo
sourceSets.main {
    resources.srcDir("../app/src/main/res")
    resources.include("font/*.ttf", "drawable/ic_*.xml", "icona.png")
}

dependencies {
    implementation(project(":core"))
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation("org.json:json:20231013")
    // il numero della finestra X dove mpv disegna il video dentro l'app (Lettore.kt)
    implementation("net.java.dev.jna:jna:5.14.0")
    testImplementation(kotlin("test"))
    // i gesti veri nelle prove (tasti, clic) sulla finestra disegnata in memoria
    @OptIn(org.jetbrains.compose.ExperimentalComposeLibrary::class)
    testImplementation(compose.uiTest)
}

compose.desktop {
    application {
        mainClass = "com.the151universe.storage.pc.MainKt"
        nativeDistributions {
            packageName = "151-storage"
            packageVersion = "1.0.0"
            linux { iconFile.set(project.file("src/main/resources/icona.png")) }
        }
    }
}

// prove in una casa ermetica: mai i dati, la config o le anteprime vere del PC
tasks.withType<Test>().configureEach {
    val casa = layout.buildDirectory.dir("casa-prove").get().asFile
    doFirst { casa.deleteRecursively(); casa.mkdirs() }
    environment("XDG_DATA_HOME", "${casa}/data")
    environment("XDG_CONFIG_HOME", "${casa}/config")
    environment("XDG_CACHE_HOME", "${casa}/cache")
    // rclone vede solo il cloud finto delle prove, mai il cloud
    environment("RCLONE_CONFIG", "${casa}/rclone.conf")
    // le prove non suonano dalle casse dell'utente
    environment("STORAGE_MPV_MUTO", "1")
    // ogni classe di prove nel suo processo: un lavoro rimasto vivo nelle prove a schermo di una (il cestino) sporcava la
    // seguente («multithreaded access to SnapshotStateObserver», 1-2 volte su 8)
    forkEvery = 1
}
