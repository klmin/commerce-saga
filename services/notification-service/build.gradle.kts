plugins {
    id("commerce.service-conventions")
}

// order.events·inventory.events 를 구독하는 소비자 (코레오그래피). 주문 알림은 로직이 거의 없어 단순 구조, 재입고 알림(ADR 0026)은 restock 패키지만 헥사고날.
// 발행하는 메시지가 없어 outbox 도 쓰지 않는다
dependencies {
    implementation(project(":libs:messaging-contract"))
    implementation("com.github.f4b6a3:uuid-creator:6.1.1") // 알림 id UUIDv7 (ADR 0018)

    implementation("org.springframework.boot:spring-boot-starter-jdbc")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    implementation("org.springframework.boot:spring-boot-starter-kafka")
    implementation("org.flywaydb:flyway-database-postgresql")
    runtimeOnly("org.postgresql:postgresql")

    testImplementation("org.testcontainers:testcontainers-postgresql")
    testImplementation("org.testcontainers:testcontainers-kafka")
    testImplementation("org.awaitility:awaitility")
}
