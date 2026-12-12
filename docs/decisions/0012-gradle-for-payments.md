# 0012: Gradle with the Kotlin DSL for the payments service

- Status: Accepted
- Date: Dec 11, 2026
- Owner: Zenish

## Context

The payments service (Java 25, Spring Boot 4) needs one build tool. The choice is Gradle or Maven; both are fully supported by Spring Boot 4 and by our CI job, which until now accepted either.

## Decision

Gradle with the Kotlin DSL (`build.gradle.kts`), through a committed Gradle wrapper at version 9.1 or later, the first line that runs on Java 25.

- Spring Initializr generates it directly, with the Spring Boot and dependency-management plugins.
- Builds are incremental and cached, which keeps the Testcontainers and jqwik suites quick to rerun locally.
- The Kotlin DSL gives type-checked, auto-completed build files in IntelliJ.
- One tool only: CI runs `./gradlew test`, and the Maven path is removed from the workflow.

## Consequences

Anyone building payments runs `./gradlew`; nobody installs Gradle. The wrapper files (`gradlew`, `gradlew.bat`, `gradle/wrapper/`) are committed in #20, when the service skeleton lands. A change to `build.gradle.kts` counts as a shared-file change: post in the group chat first.
