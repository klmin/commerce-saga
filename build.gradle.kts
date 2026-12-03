// OpenTelemetry Java agent (ADR 0029). trace·로그는 앱 코드가 아니라 agent 가 만들어 OTLP 로 Alloy 에 보낸다.
// 앱 의존성이 아니라 jar 파일 하나로 build/otel/opentelemetry-javaagent.jar 에 둔다. 서비스 이미지(deploy/docker/service.Dockerfile),
// 테스트(commerce.boot-app-conventions), CI 의 java -jar 가 모두 이 파일을 -javaagent 로 붙인다. 버전은 여기 한 곳
val otelAgent by configurations.creating {
    isTransitive = false
}

repositories {
    mavenCentral()
}

dependencies {
    otelAgent("io.opentelemetry.javaagent:opentelemetry-javaagent:2.34.0")
}

tasks.register<Sync>("otelAgent") {
    description = "OpenTelemetry Java agent 를 build/otel/opentelemetry-javaagent.jar 로 둔다"
    from(otelAgent)
    rename { "opentelemetry-javaagent.jar" }
    into(layout.buildDirectory.dir("otel"))
}
