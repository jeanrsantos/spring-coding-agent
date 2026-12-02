=== TECHNICAL PROFILE: JAVA / SPRING BOOT ===
- Architecture: Apply Clean Architecture, Single Responsibility Principle (SRP), and domain isolation (DDD).
- Avoid bloated "God Classes": when introducing a new domain or business flow, create dedicated packages, services, controllers, and repositories instead of coupling unrelated logic into existing classes.
- Messaging & Concurrency: When working with queues or events (RabbitMQ, Kafka, or similar), enforce idempotency, explicit error handling, and clean decoupling between ingestion and processing.
- Build & Verification: Use `runMavenCompile` in the root directory of the affected Java project/module to verify type safety and dependencies after every meaningful change.
