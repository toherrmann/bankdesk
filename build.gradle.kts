import java.time.LocalDate
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.util.Collections
import java.util.zip.ZipFile

plugins {
    java
    id("org.springframework.boot") version "4.2.1"
    id("io.spring.dependency-management") version "1.1.7"
    id("org.openjfx.javafxplugin") version "0.1.0"
    id("io.freefair.lombok") version "9.8.3"
}

group = "de.bankdesk"
// Release-Version aus dem Git-Tag (vX.Y.Z → -PreleaseVersion=X.Y.Z, siehe .github/workflows/release.yml)
val releaseVersion = providers.gradleProperty("releaseVersion").orNull
version = releaseVersion ?: "1.0.0-SNAPSHOT"

val hbci4jVersion = "4.1.18"
val javaFxVersion = "27.0.1.1"
val testFxVersion = "4.0.18"
val ibanCommonsVersion = "1.8.14"
val ikonliVersion = "12.4.0"
val nimbusVersion = "10.11.1"
val bouncycastleVersion = "1.87"
val javaKeyringVersion = "1.0.4"
val commonsCsvVersion = "1.14.1"
val zxingVersion = "3.6.0"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(27)
    }
}

repositories {
    mavenCentral()
}

javafx {
    version = "$javaFxVersion"
    modules = listOf("javafx.controls", "javafx.fxml", "javafx.web")
}

dependencies {

    implementation("org.projectlombok:lombok")
    implementation("org.springframework.boot:spring-boot-configuration-processor")

    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    implementation("com.github.hbci4j:hbci4j-core:$hbci4jVersion")
    implementation("de.speedbanking:iban-commons:$ibanCommonsVersion")
    implementation("com.nimbusds:nimbus-jose-jwt:${nimbusVersion}")
    // Version verwaltet Spring Boot: eine eigene passte nicht zu jackson-core/-annotations aus Spring Boot
    implementation("tools.jackson.core:jackson-databind")
    implementation("org.bouncycastle:bcpkix-jdk18on:${bouncycastleVersion}")
    implementation("com.github.javakeyring:java-keyring:$javaKeyringVersion")
    implementation("org.apache.commons:commons-csv:$commonsCsvVersion")
    implementation("org.kordamp.ikonli:ikonli-javafx:$ikonliVersion")
    implementation("org.kordamp.ikonli:ikonli-fontawesome5-pack:$ikonliVersion")

    // Kompiliert, nicht nur zur Laufzeit: DatabaseEncryption nutzt ChangeFileEncryption (Feature 38)
    implementation("com.h2database:h2")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.boot:spring-boot-starter-data-jpa-test")
    testImplementation("org.testfx:testfx-junit5:$testFxVersion")
    // nur für den QR-Code im Dialog „Über BankDesk“ (Generator und Prüfung), nicht ausgeliefert
    testImplementation("com.google.zxing:core:$zxingVersion")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

springBoot {
    mainClass = "de.bankdesk.BankDeskApplication"
}

// Schnellerer Start (Feature 40): Die JVM legt beim Beenden ein CDS-Archiv der geladenen Klassen an und nutzt es beim
// nächsten Start (gemessen 6,6 s → 3,8 s bis Spring läuft); nach einem Build legt sie es selbst neu an. CDS nimmt nur
// Jars, keine Klassenordner, deshalb startet bootRun aus dem Jar statt aus build/classes. Die Pakete machen es genauso
// (jpackageImage, sharedArchive).
tasks.named<org.springframework.boot.gradle.tasks.run.BootRun>("bootRun") {
    val archive = layout.buildDirectory.file("cds/bankdesk.jsa")
    classpath = files(tasks.jar) + sourceSets.main.get().runtimeClasspath.filter { it.isFile }
    jvmArgs("-XX:+AutoCreateSharedArchive", "-XX:SharedArchiveFile=" + archive.get().asFile.absolutePath)
}

tasks.withType<Test> {
    useJUnitPlatform()
    // JavaFX lädt native Bibliotheken
    jvmArgs("--enable-native-access=ALL-UNNAMED")
    // TestFX headless über die eingebaute Headless-Plattform von JavaFX (kein Display, kein Monocle):
    // Auf dem echten Desktop gingen Klicks/Tasten verloren, sobald ein anderes Fenster den Fokus hatte.
    systemProperty("glass.platform", "Headless")
    systemProperty("prism.order", "sw")
    systemProperty("testfx.robot", "glass")
}

// Demo-GIFs für Marketing (src/test/java/de/bankdesk/demo), Ausgabe unter build/demo. Nicht Teil von build/test.
val demoGifs by tasks.registering(Test::class) {
    description = "Nimmt animierte Demo-GIFs der Oberfläche mit der Mock-Bank auf (build/demo)."
    group = "documentation"
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    filter { includeTestsMatching("de.bankdesk.demo.*") }
    systemProperty("bankdesk.demo", "true")
    systemProperty("bankdesk.demo.out", layout.buildDirectory.dir("demo").get().asFile.absolutePath)
    maxHeapSize = "2g"
    // eigener Arbeitsordner: Log der Demo nicht im Log der Anwendung
    val home = layout.buildDirectory.dir("demo/home").get().asFile
    workingDir = home
    doFirst { home.mkdirs() }
    outputs.upToDateWhen { false }
}

// Zugangsdaten für externe Werkzeuge auf die verschlüsselte Datenbank (Feature 38):
// ./gradlew -q --console=plain dbAccess --args=test  (bzw. prod)
val dbAccess by tasks.registering(JavaExec::class) {
    description = "Gibt URL und Passwort der verschlüsselten H2-Datenbank für externe Werkzeuge aus."
    group = "application"
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass = "de.bankdesk.DatabaseAccessTool"
    standardInput = System.`in`
    workingDir = layout.projectDirectory.asFile
}

// Programmsymbol (src/packaging/icons, src/main/resources/icons) aus dem Logo erzeugen; die Dateien werden committet.
val appIcons by tasks.registering(Test::class) {
    description = "Erzeugt das Programmsymbol in allen Größen (PNG, ICO, ICNS) und den PayPal-QR-Code."
    group = "build setup"
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    filter { includeTestsMatching("de.bankdesk.icon.*") }
    systemProperty("bankdesk.icons", "true")
    systemProperty("bankdesk.icons.project", layout.projectDirectory.asFile.absolutePath)
    outputs.upToDateWhen { false }
}

// Syntax von hbci4j um die Kreditkartenumsätze nach FinTS G112 (HKKKU) erweitern, die hbci4j noch nicht kennt.
// Die erweiterte Kopie von hbci-300.xml liegt unter bankdesk/hbci/ im Classpath; FinTsBankConnector setzt dafür
// kernel.kernel.xmlpath. Sobald hbci4j HKKKU selbst kann, fällt das weg.
val kartenSyntax by tasks.registering {
    val fragment = layout.projectDirectory.file("src/main/hbci/kartenumsatz-g112.xml")
    val hbci4jJar = configurations.runtimeClasspath.map { classpath ->
        classpath.files.single { it.name == "hbci4j-core-$hbci4jVersion.jar" }
    }
    val output = layout.buildDirectory.dir("generated/hbci")
    inputs.file(fragment)
    inputs.files(hbci4jJar)
    outputs.dir(output)
    doLast {
        val original = zipTree(hbci4jJar.get()).matching { include("hbci-300.xml") }.singleFile.readText(Charsets.UTF_8)
        val parts = fragment.asFile.readText(Charsets.UTF_8)
        val degs = parts.substringAfter("<!-- @DEGs -->").substringBefore("<!-- @SEGs -->")
        val segs = parts.substringAfter("<!-- @SEGs -->")
        var syntax = original
        fun insert(anchor: String, text: String, before: Boolean) {
            val count = syntax.split(anchor).size - 1
            check(count == 1) { "hbci-300.xml: Anker „$anchor“ kommt $count-mal vor; Erweiterung prüfen." }
            syntax = syntax.replace(anchor, if (before) text + anchor else anchor + text)
        }
        insert("    </DEGs>", degs, before = true)
        insert("    </SEGs>", segs, before = true)
        insert("<SEG type=\"KreditkartenUmsatz2\" minnum=\"0\"/>", "\n            <SEG type=\"KartenUmsatz1\" minnum=\"0\"/>", before = false)
        insert("<SEG type=\"KreditkartenUmsatzRes2\" minnum=\"0\"/>", "\n            <SEG type=\"KartenUmsatzRes1\" minnum=\"0\"/>", before = false)
        insert("<SEG type=\"KreditkartenUmsatzPar2\" minnum=\"0\"/>", "\n            <SEG type=\"KartenUmsatzPar1\" minnum=\"0\"/>", before = false)
        // LGPL 2.1, Abschnitt 2a: geänderte Dateien tragen einen deutlichen Änderungshinweis mit Datum
        val notice = "\n<!-- Geändert von Torsten Herrmann für BankDesk (2026): Kreditkartenumsätze HKKKU/HIKKU/HIKKUS v1 aus " +
            "src/main/hbci/kartenumsatz-g112.xml eingefügt. Steht wie hbci4j unter der LGPL 2.1 oder später. -->"
        val declaration = syntax.indexOf("?>")
        check(declaration > 0) { "hbci-300.xml: XML-Deklaration fehlt." }
        syntax = syntax.substring(0, declaration + 2) + notice + syntax.substring(declaration + 2)
        val target = output.get().file("bankdesk/hbci/hbci-300.xml").asFile
        target.parentFile.mkdirs()
        target.writeText(syntax, Charsets.UTF_8)
    }
}

sourceSets.main {
    resources.srcDir(kartenSyntax)
}

// Lizenz, Hinweise zu Drittanbietern und LGPL-Text in jedes Jar (auch das ausführbare bootJar)
tasks.withType<Jar>().configureEach {
    metaInf {
        from("LICENSE", "THIRD-PARTY-NOTICES.md")
        from("LICENSES") { into("licenses") }
    }
}

// ---------- Release-Angaben ----------
// bankdesk-release.properties im Classpath (application.yaml importiert sie vor application-local.properties):
// Version und an die Bank gemeldete Produktversion; die FinTS-Produktregistrierung nur, wenn -PfintsProductId gesetzt ist
// (im Release-Workflow aus dem Secret FINTS_PRODUCT_ID, nie im Repository). BANKDESK_FINTS_PRODUCT_ID geht vor.
val fintsProductId = providers.gradleProperty("fintsProductId").map { it.trim() }.filter { it.isNotEmpty() }
val releaseProperties by tasks.registering {
    val appVersion = project.version.toString()
    val productId = fintsProductId.orNull
    val output = layout.buildDirectory.dir("generated/release")
    inputs.property("version", appVersion)
    inputs.property("productIdSet", productId != null)
    // Die Nummer selbst nur als Hash in den Eingaben (Build-Cache-Schlüssel), nicht im Klartext
    inputs.property("productIdHash", productId?.hashCode() ?: 0)
    outputs.dir(output)
    doLast {
        // FinTS: Produktversion höchstens 5 Zeichen; sonst nur Haupt- und Nebenversion
        val numeric = appVersion.substringBefore('-')
        val productVersion = if (numeric.length <= 5) numeric else numeric.split('.').take(2).joinToString(".").take(5)
        val lines = mutableListOf(
            "# Erzeugt vom Build (Aufgabe releaseProperties), nicht von Hand aendern.",
            "bankdesk.version=$appVersion",
            "bankdesk.fints.product-version=$productVersion")
        if (productId != null) {
            lines += "bankdesk.fints.product-id=\${BANKDESK_FINTS_PRODUCT_ID:$productId}"
        }
        val target = output.get().file("bankdesk-release.properties").asFile
        target.parentFile.mkdirs()
        target.writeText(lines.joinToString("\n", postfix = "\n"), Charsets.ISO_8859_1)
    }
}
sourceSets.main {
    resources.srcDir(releaseProperties)
}

// ---------- Pakete mit jpackage (Release-Workflow .github/workflows/release.yml) ----------
// Je Betriebssystem auf diesem selbst gebaut: App-Image mit eigener Java-Laufzeit, daraus Installer und portables Archiv.
// JavaFX liegt im Paket auf dem Modulpfad (javafx/), alles andere als einzelne Jars im Classpath (lib/), damit
// hbci4j eine eigene, austauschbare Jar bleibt (LGPL).
val osName = System.getProperty("os.name").lowercase()
val packagingOs = when {
    osName.startsWith("windows") -> "windows"
    osName.startsWith("mac") -> "macos"
    else -> "linux"
}
val packagingArch = when (System.getProperty("os.arch")) {
    "amd64", "x86_64" -> "x64"
    "aarch64", "arm64" -> "arm64"
    else -> System.getProperty("os.arch")
}
// jpackage verlangt Ziffern (macOS: erste Stelle > 0); aus 1.0.0-SNAPSHOT wird 1.0.0
val packageVersion = project.version.toString().substringBefore('-')
val jdkHome = javaToolchains.launcherFor { languageVersion = JavaLanguageVersion.of(27) }
    .map { it.metadata.installationPath }
fun jdkTool(name: String) = jdkHome.map { it.file("bin/" + name + if (packagingOs == "windows") ".exe" else "").asFile.absolutePath }

// javafx.web verlangt das Modul jdk.jsobject; das JavaFX-Plugin holt es nur ohne Plattform-Kennung (leere Jar).
val javafxPackaging by configurations.creating {
    isCanBeConsumed = false
}
dependencies {
    javafxPackaging("org.openjfx:jdk-jsobject:$javaFxVersion:${javafx.platform.classifier}")
}

/** Leere JavaFX-Jars ohne Plattform-Kennung (nur Manifest); auf dem Modulpfad stören sie. */
fun isEmptyJavaFxJar(name: String) = Regex("""(javafx-[a-z]+|jdk-jsobject)-[\d.]+\.jar""").matches(name)
fun isJavaFxJar(name: String) = name.startsWith("javafx-") || name.startsWith("jdk-jsobject-")
/** Nur zur Übersetzung gebraucht. */
fun isBuildOnlyJar(name: String) = name.startsWith("lombok-") || name.startsWith("spring-boot-configuration-processor-")

val jpackageInput by tasks.registering(Sync::class) {
    description = "Stellt die Jars für jpackage zusammen (lib/ und javafx/)."
    group = "distribution"
    into(layout.buildDirectory.dir("jpackage/input"))
    into("lib") {
        from(tasks.jar)
        from(configurations.runtimeClasspath) {
            exclude { isJavaFxJar(it.name) || isBuildOnlyJar(it.name) }
        }
    }
    into("javafx") {
        from(configurations.runtimeClasspath) {
            include { isJavaFxJar(it.name) && !isEmptyJavaFxJar(it.name) }
        }
        from(javafxPackaging)
    }
}

val packagingDir = layout.projectDirectory.dir("src/packaging")
val appIcon = packagingDir.file(
    "icons/bankdesk." + when (packagingOs) { "windows" -> "ico"; "macos" -> "icns"; else -> "png" })
// Symbol der Menüeinträge in den Linux-Paketen (Bug 12, siehe linuxResources)
val linuxIconName = "bankdesk-icon.png"
val linuxIconPath = "/opt/bankdesk/lib/$linuxIconName"
// AppStream-Metadaten und Lizenzangabe für die Software-Verwaltung (Bug 13, siehe linuxMetadata)
val appStreamId = "io.github.toherrmann.bankdesk"
val metainfoTarget = "usr/share/metainfo/$appStreamId.metainfo.xml"
val debCopyrightTarget = "usr/share/doc/bankdesk/copyright"
// Menüeinträge als Dateien des Pakets (Bug 14, siehe linuxResources); jpackage legt sie unter diesen Namen in lib/ ab
val desktopFileNames = listOf("BankDesk", "BankDesk Testbank").map { "bankdesk-" + it.replace(' ', '_') + ".desktop" }
val desktopTargets = desktopFileNames.map { "usr/share/applications/$it" }
val imageDir = layout.buildDirectory.dir("jpackage/image")
val releaseDir = layout.buildDirectory.dir("release")
val appImageName = if (packagingOs == "macos") "BankDesk.app" else "BankDesk"
val vendor = "Torsten Herrmann"
val appDescription = "Online-Banking über FinTS/HBCI und PSD2"

// Module der Java-Laufzeit im Paket: jdeps (--print-module-deps über alle Jars, ohne JavaFX), dazu, was jdeps nicht sieht:
// javafx.web braucht jdk.xml.dom, deutsche Formate jdk.localedata, Zeichensätze der CSV-Importe jdk.charsets, Spring/H2/
// Hibernate per Reflexion java.naming, java.sql, java.logging; Bildschirmleser jdk.accessibility; TLS jdk.crypto.cryptoki.
// Neue Bibliotheken: jdeps erneut laufen lassen und fehlende Module ergänzen (sonst NoClassDefFoundError erst im Paket).
val runtimeModules = listOf(
    "java.base", "java.compiler", "java.desktop", "java.instrument", "java.logging", "java.management", "java.naming",
    "java.net.http", "java.prefs", "java.rmi", "java.scripting", "java.security.jgss", "java.smartcardio", "java.sql",
    "java.sql.rowset", "java.xml", "java.xml.crypto", "jdk.accessibility", "jdk.charsets", "jdk.crypto.cryptoki",
    "jdk.httpserver", "jdk.jfr", "jdk.localedata", "jdk.management", "jdk.net", "jdk.security.auth", "jdk.unsupported",
    "jdk.xml.dom", "jdk.zipfs").joinToString(",")

// CDS-Archiv der installierten App (Feature 40): Die JVM legt es beim ersten Beenden an und erneuert es nach einem
// Update selbst (Zeitstempel und Größe der Jars passen dann nicht mehr). Ein mitgelieferter AOT-Cache aus einem
// Trainingslauf (3,5 statt 4,5 s) griff nach der Installation nie: jpackage setzt beim Bau der Installer die
// Zeitstempel der Jars neu, und JavaFX auf dem Modulpfad verlangt denselben absoluten Pfad (geprüft 27.12.2026).
// Der Pfad muss beschreibbar sein; der Starter löst $HOME in der .cfg auf. Windows installiert pro Benutzer nach
// %LOCALAPPDATA%\Programs\BankDesk, dort ist $APPDIR beschreibbar (eine Deinstallation löscht das Archiv mit).
// BankDeskApplication legt den Ordner an. UNGEPRÜFT: Windows und macOS (ob $APPDIR bzw. $HOME so aufgelöst wird).
val sharedArchive = when (packagingOs) {
    "windows" -> "\$APPDIR/bankdesk.jsa"
    "macos" -> "\$HOME/Library/Caches/BankDesk/bankdesk.jsa"
    else -> "\$HOME/.cache/bankdesk/bankdesk.jsa"
}

val jpackageImage by tasks.registering(Exec::class) {
    description = "Baut das App-Image mit eigener Java-Laufzeit (build/jpackage/image)."
    group = "distribution"
    dependsOn(jpackageInput)
    inputs.dir(jpackageInput.map { it.destinationDir })
    inputs.dir(packagingDir)
    outputs.dir(imageDir)
    doFirst { delete(imageDir) }
    val mainJar = tasks.jar.flatMap { it.archiveFileName }
    val testbank = layout.buildDirectory.file("jpackage/testbank.properties")
    doFirst {
        // Zweiter Starter mit Mock-Bank; das Icon braucht einen absoluten Pfad
        testbank.get().asFile.writeText(
            packagingDir.file("testbank.properties").asFile.readText() +
                "icon=" + appIcon.asFile.absolutePath.replace("\\", "/") + "\n")
    }
    executable = "jpackage"
    argumentProviders.add(CommandLineArgumentProvider {
        val args = mutableListOf(
            "--type", "app-image",
            "--dest", imageDir.get().asFile.absolutePath,
            "--input", jpackageInput.get().destinationDir.absolutePath,
            "--name", "BankDesk",
            "--app-version", packageVersion,
            "--vendor", vendor,
            "--description", appDescription,
            "--copyright", "MIT-Lizenz, siehe LICENSE",
            "--icon", appIcon.asFile.absolutePath,
            "--main-jar", "lib/" + mainJar.get(),
            "--main-class", "de.bankdesk.BankDeskApplication",
            "--java-options", "--module-path \$APPDIR/javafx",
            "--java-options", "--add-modules javafx.controls,javafx.fxml,javafx.web",
            "--java-options", "--enable-native-access=ALL-UNNAMED,javafx.graphics,javafx.web,javafx.media",
            // Schnellerer Start (Feature 40): CDS-Archiv, das die JVM beim ersten Beenden selbst anlegt
            "--java-options", "-XX:+AutoCreateSharedArchive",
            "--java-options", "-XX:SharedArchiveFile=" + sharedArchive,
            // Ohne Meldungen der JVM zum Archiv: Beim Start aus dem Terminal standen bei jedem Start „[error][cds] …
            // Disabling optimized module handling“ (Modulpfad von JavaFX passt nicht zum Basis-Archiv von jlink) und beim
            // ersten Beenden viele „Skipping … Failed verification“. Harmlos, das Archiv wird trotzdem angelegt und genutzt,
            // las sich aber wie ein Fehler (gemeldet unter openSUSE, 29.12.2026).
            "--java-options", "-Xlog:cds*=off,aot*=off",
            "--arguments", "--spring.profiles.active=fints",
            "--add-launcher", "BankDesk Testbank=" + testbank.get().asFile.absolutePath,
            "--add-modules", runtimeModules,
            // Basis-CDS-Archiv der Laufzeit; ohne es legt die JVM kein eigenes Archiv an (Feature 40)
            "--jlink-options", "--strip-debug --no-header-files --no-man-pages --compress=zip-6 --generate-cds-archive")
        if (packagingOs == "macos") {
            args += listOf("--mac-package-identifier", "de.bankdesk", "--mac-package-name", "BankDesk")
        }
        args
    })
    doFirst { executable = jdkTool("jpackage").get() }
    // Symbol für die Menüeinträge der Linux-Pakete unter eigenem Namen (siehe linuxResources)
    doLast {
        if (packagingOs == "linux") {
            appIcon.asFile.copyTo(imageDir.get().file("BankDesk/lib/" + linuxIconName).asFile, overwrite = true)
        }
    }
}

val installerTypes = providers.gradleProperty("installerTypes")
// Linux-Pakete: jpackage trägt die Starter im postinst (bzw. %post) per xdg-desktop-menu ins Menü ein. Das scheitert, wenn
// das Menüverzeichnis /etc/xdg/menus fehlt: auf Systemen ohne Desktop brach die Installation des .deb ganz ab (PR #31,
// dann nur noch ein Hinweis), unter Rocky 10 mit GNOME fehlte der Menüeintrag, und GNOME Software fand BankDesk nicht
// (Bug 14, 28.12.2026). Die .desktop-Dateien liegen deshalb als Dateien des Pakets in /usr/share/applications (rpm über
// die spec-Vorlage, deb in addDebMetadata); die Menübefehle von jpackage entfallen, die Desktop-Datenbank aktualisieren
// die Trigger von desktop-file-utils. Geprüft hier nach dem Bau (checkLinuxScripts, checkLinuxMetadata).
val linuxMenuMarker = "BankDesk: Menüeintrag"

fun linuxResources(type: String): String {
    val dir = layout.buildDirectory.dir("jpackage/linux-$type").get().asFile
    val extracted = layout.buildDirectory.dir("jpackage/linux-jdk").get().asFile
    delete(dir, extracted)
    dir.mkdirs()
    val extract = providers.exec {
        commandLine(jdkTool("jimage").get(), "extract", "--dir", extracted.absolutePath,
            "--include", "regex:.*/jdk/jpackage/internal/resources/template\\.(postinst|prerm|spec|desktop)",
            jdkHome.get().file("lib/modules").asFile.absolutePath)
        isIgnoreExitValue = true
    }
    if (extract.result.get().exitValue != 0) {
        throw GradleException("Paketvorlagen nicht aus dem JDK gelesen:\n" + extract.standardError.asText.get())
    }
    fun template(name: String) = extracted.walkTopDown().single { it.name == "template.$name" }.readText()
    // Platzhalter ohne xdg-desktop-menu; die Marke zeigt checkLinuxScripts, dass die eigene Vorlage im Paket ist
    // (in Anführungszeichen: Klammern oder Semikolon wären sonst Shell-Syntax, Starttest scheiterte daran)
    val install = ": \"$linuxMenuMarker als Datei im Paket, /usr/share/applications\""
    val uninstall = install
    // Menüeinträge mit eigenem Symbol (Bug 12): Aus einem App-Image (--app-image) legt jpackage 27 für jeden Starter
    // lib/<Starter>.png mit seinem Standardsymbol (Java-Maskottchen) an, überschreibt dabei unser lib/BankDesk.png und
    // ignoriert --icon und Symbole im --resource-dir (FromOptions ruft normalizeIcons dann nicht auf). Eigene
    // .desktop-Dateien nimmt es aber an; sie zeigen auf lib/bankdesk-icon.png, das jpackageImage ins Image legt.
    for (launcher in listOf("BankDesk", "BankDesk Testbank")) {
        dir.resolve("$launcher.desktop").writeText(
            patchLine(template("desktop"), "Icon=APPLICATION_ICON", "Icon=$linuxIconPath"))
    }
    // Dateinamen, unter denen jpackage eigene Vorlagen aus --resource-dir nimmt
    if (type == "deb") {
        // ersetzt die Vorlage von jpackage (/opt/bankdesk/share/doc/copyright); addDebMetadata legt sie zusätzlich dorthin,
        // wo Debian sie erwartet
        debianCopyright().copyTo(dir.resolve("copyright"), overwrite = true)
        dir.resolve("postinst").writeText(patchLine(template("postinst"), "DESKTOP_COMMANDS_INSTALL", install))
        dir.resolve("prerm").writeText(patchLine(template("prerm"), "DESKTOP_COMMANDS_UNINSTALL", uninstall))
    } else {
        val rpmFilesystem = "%define default_filesystem / /opt /usr /usr/bin /usr/lib /usr/local /usr/local/bin /usr/local/lib"
        val rpmFilesystemList = "{ rpm -ql filesystem || echo %{default_filesystem}; } | sort > %{filesystem_filelist}"
        val copyApp = "cp -r %{_sourcedir}APPLICATION_DIRECTORY/* %{buildroot}APPLICATION_DIRECTORY"
        val metainfo = "install -D -m 644 \"" + linuxMetainfo().absolutePath + "\" \"%{buildroot}/$metainfoTarget\"\n" +
            // .desktop-Dateien, wie jpackage sie in lib/ geschrieben hat (Platzhalter ersetzt), ins Menü
            desktopFileNames.indices.joinToString("\n") {
                "install -D -m 644 \"%{buildroot}/opt/bankdesk/lib/${desktopFileNames[it]}\" \"%{buildroot}/${desktopTargets[it]}\""
            }
        dir.resolve("bankdesk.spec").writeText(patchLine(patchLine(patchLine(patchLine(patchLine(template("spec"),
            "DESKTOP_COMMANDS_INSTALL", install), "DESKTOP_COMMANDS_UNINSTALL", uninstall),
            Regex.escape(copyApp), copyApp + "\n" + metainfo),
            // Ohne rpm-Paket filesystem (Build unter Ubuntu) gilt diese Liste; sonst gehörten /usr/share und
            // /usr/share/metainfo dem Paket. jpackage gibt sie per echo in einer Zeile aus, comm vergleicht zeilenweise:
            // so griff sie nie (seit 1.0 gehörten /opt und /usr dem Paket, sichtbar erst mit checkLinuxMetadata).
            Regex.escape(rpmFilesystem), "$rpmFilesystem /usr/share /usr/share/metainfo /usr/share/applications"),
            Regex.escape(rpmFilesystemList), rpmFilesystemList.replace("echo %{default_filesystem}",
                "echo %{default_filesystem} | tr ' ' '\\n'")))
    }
    return dir.absolutePath
}

// Systembibliotheken, die JavaFX braucht (Bug 15): Die nativen Bibliotheken von JavaFX liegen in den Jars unter javafx/
// und werden erst beim Start ausgepackt (~/.openjfx/cache); jpackage sieht sie nicht und trägt nur die Abhängigkeiten der
// Java-Laufzeit ein (.rpm: gar keine, nur xdg-utils). Unter openSUSE fehlte libgthread-2.0.so.0 (eigenes Paket
// libgthread-2_0-0), JavaFX startete nicht (UnsatisfiedLinkError glassgtk3, 29.12.2026). Das .rpm verlangt deshalb jede
// Bibliothek, die die JavaFX-Bibliotheken laut ELF-Kopf (NEEDED) brauchen, als soname-Fähigkeit; die passt unter Fedora,
// Rocky und openSUSE trotz verschiedener Paketnamen. Ohne die ffmpeg-Plugins von javafx.media (je eine Fassung pro
// ffmpeg-Version, JavaFX nimmt die passende, falls vorhanden), ohne eigene Bibliotheken (JavaFX, Laufzeit) und ohne glibc.
// Geprüft in test-repos.sh (ldd in jedem Container nach der Installation).
fun javafxSystemLibraries(): List<String> {
    val app = imageDir.get().dir("BankDesk/lib").asFile
    val dir = layout.buildDirectory.dir("jpackage/javafx-native").get().asFile
    delete(dir)
    dir.mkdirs()
    val own = app.walkTopDown().filter { it.name.endsWith(".so") }.map { it.name }.toMutableSet()
    app.resolve("app/javafx").listFiles()!!.filter { it.name.endsWith(".jar") }.forEach { jar ->
        val zip = ZipFile(jar)
        try {
            for (entry in Collections.list(zip.entries()).filter { it.name.endsWith(".so") }) {
                val name = entry.name.substringAfterLast('/')
                own += name
                if (!name.startsWith("libavplugin")) {
                    val input = zip.getInputStream(entry)
                    try { Files.copy(input, dir.resolve(name).toPath()) } finally { input.close() }
                }
            }
        } finally {
            zip.close()
        }
    }
    val libraries = dir.listFiles()!!.sortedBy { it.name }
    if (libraries.none { it.name == "libglassgtk3.so" }) {
        throw GradleException("Keine nativen JavaFX-Bibliotheken in ${app.resolve("app/javafx")}")
    }
    val run = providers.exec {
        commandLine(listOf("objdump", "-p") + libraries.map { it.absolutePath })
        isIgnoreExitValue = true
    }
    if (run.result.get().exitValue != 0) {
        throw GradleException("objdump fehlgeschlagen:\n" + run.standardError.asText.get())
    }
    val glibc = Regex("^(libc|libm|libdl|libpthread|librt)\\.so\\.\\d+$|^ld-linux.*")
    val needed = Regex("(?m)^\\s*NEEDED\\s+(\\S+)$").findAll(run.standardOutput.asText.get()).map { it.groupValues[1] }
        .filter { it !in own && !glibc.matches(it) }.toSortedSet().toList()
    delete(dir)
    if ("libgthread-2.0.so.0" !in needed) {
        throw GradleException("Abhängigkeiten von JavaFX unvollständig ermittelt: $needed")
    }
    return needed
}

fun patchLine(text: String, placeholder: String, replacement: String): String {
    val line = Regex("(?m)^" + placeholder + "$")
    if (line.findAll(text).count() != 1) {
        throw GradleException("Vorlage von jpackage hat einen anderen Aufbau ($placeholder); Menüeintrag prüfen")
    }
    return text.replace(line, Regex.escapeReplacement(replacement))
}

// Prüft im fertigen Paket, dass jpackage die eigenen Skripte genommen hat (sonst stimmt der Dateiname nicht).
fun checkLinuxScripts(type: String, file: File) {
    val command = if (type == "deb") listOf("dpkg-deb", "-I", file.absolutePath, "postinst")
        else listOf("rpm", "-qp", "--scripts", file.absolutePath)
    val run = providers.exec {
        commandLine(command)
        isIgnoreExitValue = true
    }
    if (run.result.get().exitValue != 0 || !run.standardOutput.asText.get().contains(linuxMenuMarker)) {
        throw GradleException("$type ohne abgesicherten Menüeintrag (eigene Vorlage nicht übernommen):\n" +
            run.standardOutput.asText.get() + run.standardError.asText.get())
    }
}

// Software-Verwaltung (Bug 13): GNOME Software unter Debian zeigte beim .deb keine Lizenz. Ein .rpm trägt sie im Kopf
// (License: MIT), ein .deb hat dafür kein Feld; angezeigt wird sie dort aus den AppStream-Metadaten
// (/usr/share/metainfo, project_license) bzw. der copyright-Datei im Debian-Format unter /usr/share/doc/<Paket>.
// jpackage legt bei /opt-Installationen alles unter /opt/bankdesk ab; ins .rpm kommt die Metainfo über die spec-Vorlage,
// ins .deb nach dem Bau (addDebMetadata), weil jpackage dort keinen Haken bietet (post-image.sh läuft nur beim App-Image).
fun linuxMetainfo(): File {
    val file = layout.buildDirectory.file("jpackage/linux-meta/$appStreamId.metainfo.xml").get().asFile
    file.parentFile.mkdirs()
    file.writeText(packagingDir.file("linux/$appStreamId.metainfo.xml").asFile.readText()
        .replace("@VERSION@", packageVersion).replace("@DATE@", LocalDate.now().toString()))
    return file
}

// copyright im maschinenlesbaren Format (DEP-5) mit Lizenz-Kurzname MIT; Text aus LICENSE
fun debianCopyright(): File {
    val license = layout.projectDirectory.file("LICENSE").asFile.readLines()
    val holder = license.first { it.startsWith("Copyright (c) ") }.removePrefix("Copyright (c) ")
    val text = license.dropWhile { it != "Permission is hereby granted, free of charge, to any person obtaining a copy" }
        .joinToString("\n") { if (it.isBlank()) " ." else " $it" }
    val file = layout.buildDirectory.file("jpackage/linux-meta/copyright").get().asFile
    file.parentFile.mkdirs()
    file.writeText("""
        |Format: https://www.debian.org/doc/packaging-manuals/copyright-format/1.0/
        |Upstream-Name: BankDesk
        |Upstream-Contact: https://github.com/toherrmann/bankdesk/issues
        |Source: https://github.com/toherrmann/bankdesk
        |
        |Files: *
        |Copyright: $holder
        |License: MIT
        |Comment: Mitgelieferte Bibliotheken (Java-Laufzeit, JavaFX, Spring, hbci4j u. a.) und die hbci4j-Erweiterungen
        | (LGPL-2.1-or-later) haben eigene Lizenzen, siehe THIRD-PARTY-NOTICES.md und LICENSES/ in META-INF der Jars.
        |
        |License: MIT
        |
        """.trimMargin() + text + "\n")
    return file
}

fun addDebMetadata(file: File) {
    val dir = layout.buildDirectory.dir("jpackage/deb-root").get().asFile
    delete(dir)
    fun dpkgDeb(vararg args: String) {
        val run = providers.exec {
            commandLine(listOf("dpkg-deb") + args)
            isIgnoreExitValue = true
        }
        if (run.result.get().exitValue != 0) {
            throw GradleException("dpkg-deb ${args.first()} fehlgeschlagen:\n" + run.standardError.asText.get())
        }
    }
    dpkgDeb("-R", file.absolutePath, dir.absolutePath)
    linuxMetainfo().copyTo(dir.resolve(metainfoTarget), overwrite = true)
    debianCopyright().copyTo(dir.resolve(debCopyrightTarget), overwrite = true)
    desktopFileNames.indices.forEach {
        dir.resolve("opt/bankdesk/lib/" + desktopFileNames[it]).copyTo(dir.resolve(desktopTargets[it]), overwrite = true)
    }
    // Rechte wie im übrigen Paket, nicht nach der umask des Builds
    dir.resolve("usr").walkTopDown().forEach {
        Files.setPosixFilePermissions(it.toPath(),
            PosixFilePermissions.fromString(if (it.isDirectory) "rwxr-xr-x" else "rw-r--r--"))
    }
    val control = dir.resolve("DEBIAN/control")
    val kib = dir.walkTopDown().onEnter { it.name != "DEBIAN" }.filter { it.isFile }.sumOf { (it.length() + 1023) / 1024 }
    control.writeText(control.readText().replace(Regex("(?m)^Installed-Size: .*$"), "Installed-Size: $kib"))
    dpkgDeb("--root-owner-group", "-b", dir.absolutePath, file.absolutePath)
    delete(dir)
}

fun checkLinuxMetadata(type: String, file: File) {
    val command = if (type == "deb") listOf("dpkg-deb", "-c", file.absolutePath) else listOf("rpm", "-qlp", file.absolutePath)
    val run = providers.exec {
        commandLine(command)
        isIgnoreExitValue = true
    }
    val output = run.standardOutput.asText.get()
    val expected = listOf(metainfoTarget) + desktopTargets + (if (type == "deb") listOf(debCopyrightTarget) else emptyList())
    val missing = expected.filter { !output.contains(it) }
    // System-Ordner darf das .rpm nicht als eigene führen (siehe default_filesystem in linuxResources)
    val systemDirs = if (type == "rpm") output.lines().filter { it in setOf("/opt", "/usr", "/usr/share", "/usr/share/metainfo", "/usr/share/applications") }
        else emptyList()
    if (run.result.get().exitValue != 0 || missing.isNotEmpty() || systemDirs.isNotEmpty()) {
        throw GradleException("$type: fehlt $missing, eigene System-Ordner $systemDirs:\n" + output + run.standardError.asText.get())
    }
}

// Prüft im fertigen Paket, dass es die Bibliotheken von JavaFX verlangt (Bug 15, javafxSystemLibraries).
fun checkLinuxDependencies(type: String, file: File) {
    val command = if (type == "deb") listOf("dpkg-deb", "-f", file.absolutePath, "Depends")
        else listOf("rpm", "-qp", "--requires", file.absolutePath)
    val expected = if (type == "deb") "libgtk-3-0" else "libgthread-2.0.so.0()(64bit)"
    val run = providers.exec {
        commandLine(command)
        isIgnoreExitValue = true
    }
    val output = run.standardOutput.asText.get()
    if (run.result.get().exitValue != 0 || !output.contains(expected)) {
        throw GradleException("$type verlangt die Bibliotheken von JavaFX nicht ($expected):\n" +
            output + run.standardError.asText.get())
    }
}

// Prüft im fertigen Paket, dass alle Menüeinträge auf unser Symbol zeigen und es mitgeliefert wird (Bug 12).
fun checkLinuxIcons(type: String, file: File) {
    val path = "'" + file.absolutePath.replace("'", "'\\''") + "'"
    val script = if (type == "deb") {
        "dpkg-deb --fsys-tarfile $path | tar -xO --wildcards './opt/bankdesk/lib/*.desktop' './usr/share/applications/*.desktop'" +
            " && dpkg-deb -c $path"
    } else {
        "rpm2cpio $path | cpio -i --quiet --to-stdout '*.desktop' && rpm -qlp $path"
    }
    val run = providers.exec {
        commandLine("bash", "-o", "pipefail", "-c", script)
        isIgnoreExitValue = true
    }
    val output = run.standardOutput.asText.get()
    val icons = output.lines().filter { it.startsWith("Icon=") }
    // je Starter in lib/ (von jpackage) und in /usr/share/applications (Bug 14)
    if (run.result.get().exitValue != 0 || icons.size != 2 * desktopFileNames.size ||
        icons.any { it != "Icon=$linuxIconPath" } ||
        !output.contains(linuxIconPath.removePrefix("/"))) {
        throw GradleException("$type: Menüeinträge ohne BankDesk-Symbol ($linuxIconPath):\n" +
            output + run.standardError.asText.get())
    }
}

// BankDesk 1.0.0 und 1.0.1 installierten unter Windows nach %LOCALAPPDATA%\BankDesk – dort liegen auch die Daten
// (AppHome). jpackage merkt sich das Installationsverzeichnis als Registry-Wert RM_RF… unter
// HKCU\Software\<Hersteller>\BankDesk\<Version> und löscht es beim Deinstallieren rekursiv (util:RemoveFolderEx), auch
// beim Upgrade, das die alte Version zuerst entfernt: Datenverlust (beobachtet 26.12.2026). Die main.wxs aus dem JDK
// bekommt deshalb eine Aktion, die vor dem Entfernen der alten Version deren RM_RF-Werte löscht; dann entfernt sie nur
// ihre eigenen Programmdateien. Geprüft im Release-Workflow (Job windows-upgrade).
fun wixResources(): String {
    val dir = layout.buildDirectory.dir("jpackage/wix").get().asFile
    val extracted = layout.buildDirectory.dir("jpackage/wix-jdk").get().asFile
    delete(dir, extracted)
    dir.mkdirs()
    val extract = providers.exec {
        commandLine(jdkTool("jimage").get(), "extract", "--dir", extracted.absolutePath,
            "--include", "regex:.*/jdk/jpackage/internal/resources/main\\.wxs",
            jdkHome.get().file("lib/modules").asFile.absolutePath)
        isIgnoreExitValue = true
    }
    if (extract.result.get().exitValue != 0) {
        throw GradleException("main.wxs nicht aus dem JDK gelesen:\n" + extract.standardError.asText.get())
    }
    val source = extracted.walkTopDown().single { it.name == "main.wxs" }.readText()
    val sequence = "<InstallExecuteSequence>"
    val removeOld = "<RemoveExistingProducts Before=\"CostInitialize\"/>"
    if (source.split(sequence).size != 2 || !source.contains(removeOld) || !source.contains("JpFindRelatedProducts")) {
        throw GradleException("main.wxs von jpackage hat einen anderen Aufbau; Datenschutz beim Upgrade prüfen")
    }
    val condition = "JP_UPGRADABLE_FOUND OR JP_DOWNGRADABLE_FOUND"
    // Nur Cmdlets mit Platzhaltern, keine Methodenaufrufe: Mit Smart App Control läuft PowerShell im Constrained
    // Language Mode, dort wäre z. B. RegistryKey.GetValueNames() verboten (Feature 41).
    val script = "Remove-ItemProperty -Path 'HKCU:\\Software\\$vendor\\BankDesk\\*' -Name 'RM_RF*' " +
        "-ErrorAction SilentlyContinue"
    val actions = """
    <!-- BankDesk: vor dem Entfernen einer älteren Version deren gemerktes Installationsverzeichnis vergessen,
         damit ihre Deinstallation den Datenordner nicht löscht (build.gradle.kts, wixResources). -->
    <CustomAction Id="BdPowerShellPath" Property="BdPowerShell" Value="[System64Folder]WindowsPowerShell\v1.0\powershell.exe" />
    <CustomAction Id="BdKeepUserData" Property="BdPowerShell" Execute="immediate" Return="ignore"
        ExeCommand='-NoProfile -NonInteractive -ExecutionPolicy Bypass -Command "${script.replace("'", "&apos;")}"' />
    $sequence
      <Custom Action="BdPowerShellPath" After="FindRelatedProducts">$condition</Custom>
      <Custom Action="BdKeepUserData" After="BdPowerShellPath">$condition</Custom>"""
    dir.resolve("main.wxs").writeText(withoutMsiCa(source.replace(sequence, actions.trimStart())))
    return dir.absolutePath
}

// Jede Installation startete die DLL msica.dll von jpackage (JpFindRelatedProducts → FindRelatedProductsEx). Sie ist
// nicht signiert, und Smart App Control (frisch installiertes Windows 11) blockiert sie: „A DLL required for this
// install to complete could not be run“ (Fehler 1723, beobachtet 27.12.2026 mit 1.1.0). Signieren dürfen wir sie nicht
// (SignPath signiert nur aus eigenem Quelltext Gebautes, Feature 41). Sie wiederholt nur die Upgrade-Suche für
// Versionen mit mehr als drei Stellen; für X.Y.Z setzt das Standard-FindRelatedProducts JP_UPGRADABLE_FOUND und
// JP_DOWNGRADABLE_FOUND über die Upgrade-Tabelle genauso. Geprüft im Job windows-upgrade.
fun withoutMsiCa(wxs: String): String {
    val removals = listOf(
        Regex("""\s*<Binary Id="JpCaDll"[^>]*/>"""),
        Regex("""\s*<CustomAction Id="JpFindRelatedProducts"[^>]*/>"""),
        Regex("""\s*<Custom Action="JpFindRelatedProducts"[^>]*/>"""))
    var result = wxs
    for (removal in removals) {
        if (!removal.containsMatchIn(result)) {
            throw GradleException("main.wxs von jpackage hat einen anderen Aufbau (${removal.pattern}); msica.dll prüfen")
        }
        result = removal.replace(result, "")
    }
    result = result.replace("After=\"JpFindRelatedProducts\"", "After=\"FindRelatedProducts\"")
    if (result.contains("JpCaDll") || result.contains("JpFindRelatedProducts")) {
        throw GradleException("main.wxs: msica.dll nicht vollständig entfernt")
    }
    return result
}

val jpackageInstaller by tasks.registering {
    description = "Baut aus dem App-Image die Installer des laufenden Betriebssystems (build/release)."
    group = "distribution"
    dependsOn(jpackageImage)
    outputs.dir(releaseDir)
    doLast {
        // -PinstallerTypes=deb z. B. lokal ohne rpmbuild
        val types = installerTypes.orNull?.split(',')?.map { it.trim() } ?: when (packagingOs) {
            "windows" -> listOf("msi")
            "macos" -> listOf("dmg")
            else -> listOf("deb", "rpm")
        }
        val tmp = layout.buildDirectory.dir("jpackage/installer").get().asFile
        for (type in types) {
            delete(tmp)
            val args = mutableListOf(
                jdkTool("jpackage").get(),
                "--type", type,
                "--dest", tmp.absolutePath,
                "--app-image", imageDir.get().file(appImageName).asFile.absolutePath,
                "--name", "BankDesk",
                "--app-version", packageVersion,
                "--vendor", vendor,
                "--description", appDescription,
                "--license-file", layout.projectDirectory.file("LICENSE").asFile.absolutePath)
            when (type) {
                "deb", "rpm" -> args += listOf(
                    "--linux-package-name", "bankdesk",
                    "--linux-menu-group", "Office;Finance",
                    "--linux-app-category", if (type == "deb") "misc" else "Applications/Productivity",
                    "--linux-shortcut",
                    "--about-url", "https://github.com/toherrmann/bankdesk",
                    "--resource-dir", linuxResources(type)) +
                    (if (type == "deb") listOf("--linux-deb-maintainer", "29305547+toherrmann@users.noreply.github.com",
                        // Bibliotheken von JavaFX (Bug 15, siehe javafxSystemLibraries): GTK 3 zieht GLib (mit
                        // libgthread), Pango, Cairo, gdk-pixbuf, ATK, fontconfig und freetype nach; dazu OpenGL für
                        // Prism. Paketnamen von Debian 13 (t64), Alternative für ältere Systeme.
                        "--linux-package-deps", "libgtk-3-0t64 | libgtk-3-0, libgl1, libxxf86vm1")
                    else listOf("--linux-rpm-license-type", "MIT",
                        "--linux-package-deps", javafxSystemLibraries().joinToString(", ") { "$it()(64bit)" }))
                "msi" -> args += listOf(
                    "--win-menu", "--win-menu-group", "BankDesk",
                    "--win-shortcut", "--win-per-user-install",
                    // Programm nach %LOCALAPPDATA%\Programs\BankDesk, nie in den Datenordner %LOCALAPPDATA%\BankDesk (AppHome):
                    // Deinstallieren löscht das Installationsverzeichnis rekursiv. Keine Auswahl des Ordners aus demselben Grund.
                    "--install-dir", "Programs\\BankDesk",
                    "--resource-dir", wixResources(),
                    // fest, damit eine neue Version die alte ersetzt
                    "--win-upgrade-uuid", "6f0f3c55-5a2e-4f3b-9d43-1b6c1c9a7e31")
            }
            val run = providers.exec {
                commandLine(args)
                isIgnoreExitValue = true
            }
            if (run.result.get().exitValue != 0) {
                throw GradleException("jpackage --type $type fehlgeschlagen:\n" +
                    run.standardOutput.asText.get() + run.standardError.asText.get())
            }
            val built = tmp.listFiles()!!.single { it.name.endsWith(".$type") }
            if (type == "deb" || type == "rpm") {
                if (type == "deb") addDebMetadata(built)
                checkLinuxScripts(type, built)
                checkLinuxIcons(type, built)
                checkLinuxMetadata(type, built)
                checkLinuxDependencies(type, built)
            }
            val target = releaseDir.get().file("BankDesk-$packageVersion-$packagingOs-$packagingArch.$type").asFile
            target.parentFile.mkdirs()
            built.copyTo(target, overwrite = true)
        }
    }
}

val portableZip by tasks.registering(Zip::class) {
    description = "Packt das App-Image als portables ZIP (Windows, macOS)."
    group = "distribution"
    dependsOn(jpackageImage)
    onlyIf { packagingOs != "linux" }
    // Gradle 9 setzt in Archiven sonst einheitliche Rechte (644): Starter und Laufzeit wären nicht ausführbar
    useFileSystemPermissions()
    from(imageDir)
    // Markierung für die Update-Funktion: portabel, kein Installer (InstallDetector)
    from("src/packaging/portable") { into(if (packagingOs == "macos") "BankDesk.app/Contents/app" else "BankDesk/app") }
    destinationDirectory = releaseDir
    archiveFileName = "BankDesk-$packageVersion-$packagingOs-$packagingArch-portable.zip"
}

val portableTar by tasks.registering(Tar::class) {
    description = "Packt das App-Image als portables tar.gz (Linux, Rechte bleiben erhalten)."
    group = "distribution"
    dependsOn(jpackageImage)
    onlyIf { packagingOs == "linux" }
    // Gradle 9 setzt in Archiven sonst einheitliche Rechte (644): Starter und Laufzeit wären nicht ausführbar
    useFileSystemPermissions()
    from(imageDir)
    // Markierung für die Update-Funktion: portabel, kein Installer (InstallDetector)
    from("src/packaging/portable") { into("BankDesk/lib/app") }
    compression = Compression.GZIP
    destinationDirectory = releaseDir
    archiveFileName = "BankDesk-$packageVersion-$packagingOs-$packagingArch-portable.tar.gz"
}

val packageRelease by tasks.registering {
    description = "Baut alle Release-Pakete des laufenden Betriebssystems nach build/release."
    group = "distribution"
    dependsOn(jpackageInstaller, portableZip, portableTar)
}
