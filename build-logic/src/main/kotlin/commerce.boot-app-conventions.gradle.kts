// 독립 실행되는 Spring Boot 앱 공통 (services/*, gateway): 관측성, 테스트
plugins {
    id("commerce.java-conventions")
    id("org.springframework.boot")
    id("io.spring.dependency-management")
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    // /actuator/prometheus (Prometheus 가 긁어 간다, ADR 0013). 메트릭은 Micrometer 그대로
    runtimeOnly("io.micrometer:micrometer-registry-prometheus")
    // trace·로그는 OpenTelemetry Java agent 가 만든다 (ADR 0029). 코드는 API 만 쓴다(agent 가 없으면 아무 일도 하지 않는다)
    implementation("io.opentelemetry:opentelemetry-api")
    // access token(JWT) 검증 (ADR 0008). Gateway 1차, 서비스마다 다시 검증
    implementation("org.springframework.boot:spring-boot-starter-security-oauth2-resource-server")

    testImplementation("org.springframework.boot:spring-boot-starter-security-test")
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter")
    testImplementation("com.tngtech.archunit:archunit-junit5:1.5.1")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

// Docker 이미지에는 실행 jar(bootJar) 하나만 쓴다
tasks.jar {
    enabled = false
}

// agent jar (루트 build.gradle.kts 의 otelAgent)와 공통 설정. 이미지 빌드·CI 의 java -jar 도 같은 두 파일을 쓴다
val otelAgentJar = rootProject.layout.buildDirectory.file("otel/opentelemetry-javaagent.jar")
val otelAgentConfig = rootProject.layout.projectDirectory.file("deploy/otel/agent.properties")

tasks.named("bootJar") {
    dependsOn(":otelAgent")
}

// 테스트도 agent 를 붙여 돌린다: Kafka 헤더 traceparent 를 잇는 것(리스너·relay·Saga 재전송)은 agent 계측이 하므로
// agent 없이 테스트하면 실제 전파를 확인할 수 없다. 내보내기는 끈다(수집기가 없다)
tasks.withType<Test>().configureEach {
    dependsOn(":otelAgent")
    // 통합 테스트는 Kafka Connect 없이 돈다. 기본(Debezium)이면 outbox 쓰기가 롤백되므로 스케줄러 relay 로 (ADR 0004)
    environment("OUTBOX_RELAY_ENABLED", "true")
    jvmArgumentProviders.add(CommandLineArgumentProvider {
        listOf(
            "-javaagent:${otelAgentJar.get().asFile.absolutePath}",
            "-Dotel.javaagent.configuration-file=${otelAgentConfig.asFile.absolutePath}",
            "-Dotel.traces.exporter=none",
            "-Dotel.logs.exporter=none",
        )
    })
}

// ./gradlew bootRun 도 agent 를 붙인다 (로컬 infra 의 Alloy: agent.properties 의 http://localhost:4328)
tasks.named<org.springframework.boot.gradle.tasks.run.BootRun>("bootRun") {
    dependsOn(":otelAgent")
    jvmArgumentProviders.add(CommandLineArgumentProvider {
        listOf(
            "-javaagent:${otelAgentJar.get().asFile.absolutePath}",
            "-Dotel.javaagent.configuration-file=${otelAgentConfig.asFile.absolutePath}",
        )
    })
}
