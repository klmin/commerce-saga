plugins {
    id("commerce.service-conventions")
}

dependencies {
    implementation(project(":libs:messaging-contract"))
    implementation(project(":libs:outbox"))

    // 애그리거트 id 는 UUIDv7 (시간순이라 PK 인덱스 삽입이 끝에 몰림, JDK 25 에는 v7 생성기가 없음)
    implementation("com.github.f4b6a3:uuid-creator:6.1.1")

    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    implementation("org.springframework.boot:spring-boot-starter-kafka")
    // product-service 가격 조회 (ADR 0016). HTTP Interface + Boot 가 구성한 RestClient 라 trace 문맥이 이어진다
    implementation("org.springframework.boot:spring-boot-starter-restclient")
    // 동기 호출 서킷 브레이커 (ADR 0016 보완). payment 와 같은 버전
    implementation("io.github.resilience4j:resilience4j-circuitbreaker:2.3.0")
    implementation("org.flywaydb:flyway-database-postgresql")
    runtimeOnly("org.postgresql:postgresql")

    testImplementation("org.testcontainers:testcontainers-postgresql")
    testImplementation("org.testcontainers:testcontainers-kafka")
    testImplementation("org.awaitility:awaitility")
}
