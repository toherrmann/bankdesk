plugins {
    java
    id("org.springframework.boot") version "4.0.4"
    id("io.spring.dependency-management") version "1.1.7"
    id("org.openjfx.javafxplugin") version "0.1.0"
    id("io.freefair.lombok") version "9.8.0"
}

group = "de.bankdesk"
version = "0.1.0-SNAPSHOT"

val hbci4jVersion = "4.1.8"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(27)
    }
}

repositories {
    mavenCentral()
}

javafx {
    version = "27.0.1.1"
    modules = listOf("javafx.controls", "javafx.fxml")
}

dependencies {

    implementation("org.projectlombok:lombok")
    implementation("org.springframework.boot:spring-boot-configuration-processor")

    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("com.github.hbci4j:hbci4j-core:$hbci4jVersion")

    runtimeOnly("com.h2database:h2")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

springBoot {
    mainClass = "de.bankdesk.BankDeskApplication"
}

tasks.withType<Test> {
    useJUnitPlatform()
}
