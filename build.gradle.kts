plugins {
    java
    id("org.springframework.boot") version "4.2.1"
    id("io.spring.dependency-management") version "1.1.7"
    id("org.openjfx.javafxplugin") version "0.1.0"
    id("io.freefair.lombok") version "9.8.3"
}

group = "de.bankdesk"
version = "0.1.0-SNAPSHOT"

val hbci4jVersion = "4.1.18"
val javaFxVersion = "27.0.1.1"
val testFxVersion = "4.0.18"
val ibanCommonsVersion = "1.8.14"
val ikonliVersion = "12.4.0"
val nimbusVersion = "10.11.1"
val bouncycastleVersion = "1.87"
val javaKeyringVersion = "1.0.4"
val commonsCsvVersion = "1.14.1"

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

    runtimeOnly("com.h2database:h2")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.boot:spring-boot-starter-data-jpa-test")
    testImplementation("org.testfx:testfx-junit5:$testFxVersion")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

springBoot {
    mainClass = "de.bankdesk.BankDeskApplication"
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
