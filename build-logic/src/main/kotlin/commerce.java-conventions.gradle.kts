// 모든 모듈 공통: Java 25 툴체인, 포맷 검사, 테스트 설정
plugins {
    java
    id("com.diffplug.spotless")
}

group = "com.klmin.commerce"
version = "0.0.1-SNAPSHOT"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

repositories {
    mavenCentral()
}

// 포맷은 기계가 정한다. main 과 비교해 바뀐 파일만 보므로 기존 코드는 고칠 때 함께 정리된다.
// check 에 붙어 있어 build(CI)에서 막는다. 고치기: ./gradlew spotlessApply
spotless {
    ratchetFrom("origin/main")
    java {
        target("src/*/java/**/*.java")
        palantirJavaFormat("2.103.0")
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.compilerArgs.add("-parameters")
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    testLogging {
        // Docker가 없어 skip된 테스트를 CI 로그에서 바로 보이게
        events("skipped", "failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
    addTestListener(object : TestListener {
        override fun beforeSuite(suite: TestDescriptor) {}
        override fun beforeTest(testDescriptor: TestDescriptor) {}
        override fun afterTest(testDescriptor: TestDescriptor, result: TestResult) {}
        override fun afterSuite(suite: TestDescriptor, result: TestResult) {
            if (suite.parent == null) {
                println(
                    "${project.path} Tests: ${result.testCount}, passed: ${result.successfulTestCount}, " +
                        "failed: ${result.failedTestCount}, skipped: ${result.skippedTestCount}"
                )
            }
        }
    })
}
