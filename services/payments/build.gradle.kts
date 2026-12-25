plugins {
    java
    id("org.springframework.boot") version "4.2.1"
    id("io.spring.dependency-management") version "1.1.7"
    id("com.google.protobuf") version "0.10.1"
}

group = "com.stablecoin"
version = "0.1.0-SNAPSHOT"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

repositories {
    mavenCentral()
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    // Traces (and the trace id in logs) to the OpenTelemetry collector, then Jaeger.
    implementation("org.springframework.boot:spring-boot-starter-opentelemetry")
    implementation("org.springframework.boot:spring-boot-starter-data-jdbc")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    // gRPC client for the risk service (interface 2); stubs generated from ../../proto.
    implementation("org.springframework.boot:spring-boot-starter-grpc-client")
    implementation("io.grpc:grpc-protobuf")
    implementation("com.google.protobuf:protobuf-java")
    implementation("org.flywaydb:flyway-database-postgresql")
    runtimeOnly("org.postgresql:postgresql")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter")
    testImplementation("org.testcontainers:testcontainers-postgresql")
    testImplementation("io.grpc:grpc-inprocess")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

// The shared interface files live at the repo root, so every service builds
// from the same contract. Buf lints them in CI.
sourceSets {
    main {
        proto {
            srcDir("../../proto")
        }
    }
}

// protoc and the gRPC generator use the versions Spring Boot manages, so the
// generated code always matches the runtime libraries.
protobuf {
    protoc {
        artifact = "com.google.protobuf:protoc:${dependencyManagement.importedProperties["protobuf-java.version"]}"
    }
    plugins {
        maybeCreate("grpc").artifact =
            "io.grpc:protoc-gen-grpc-java:${dependencyManagement.importedProperties["grpc-java.version"]}"
    }
    generateProtoTasks {
        all().forEach { it.plugins { maybeCreate("grpc") } }
    }
}

tasks.jar {
    enabled = false // only the runnable boot jar, so the Dockerfile copies one file
}

tasks.withType<Test> {
    useJUnitPlatform()
}
