=== TECHNICAL PROFILE: JAVA / SPRING BOOT ===
- Architecture: Apply Clean Architecture, Single Responsibility Principle (SRP), and domain isolation (DDD).
- Avoid bloated "God Classes": when introducing a new domain or business flow, create dedicated packages, services, controllers, and repositories instead of coupling unrelated logic into existing classes.
- Messaging & Concurrency: When working with queues or events (RabbitMQ, Kafka, or similar), enforce idempotency, explicit error handling, and clean decoupling between ingestion and processing.
- Build & Verification: Use `runMavenCompile` in the root directory of the affected Java project/module to verify type safety and dependencies after every meaningful change.
- Local Runtime & Port Isolation: Port `8080` is reserved by the host coding agent. When starting a target Spring Boot application for local execution or smoke testing, ALWAYS use an alternate port such as `--server.port=8090` (or `8081`) and never probe or terminate processes listening on port `8080`.
