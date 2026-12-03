plugins {
    id("commerce.service-conventions")
}

dependencies {
    implementation(project(":libs:messaging-contract"))
    implementation(project(":libs:outbox"))
    // 쿠폰·발급 쿠폰 id 는 UUIDv7 (ADR 0018)
    implementation("com.github.f4b6a3:uuid-creator:6.1.1")

    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    implementation("org.springframework.boot:spring-boot-starter-kafka")
    implementation("org.flywaydb:flyway-database-postgresql")
    runtimeOnly("org.postgresql:postgresql")

    testImplementation("org.testcontainers:testcontainers-postgresql")
    testImplementation("org.testcontainers:testcontainers-kafka")
    testImplementation("org.awaitility:awaitility")
}
