# DELOS Linux backend

Java 17 backend source handoff for Michal on `lee/backend-fixes`. Implemented
API 2 / IPC 1 are provisional for integration review; API 1 remains a rollback
adapter. Moonlight's native worker retains media processing. API/service models
have no GUI dependency; the IPC/client layer uses pinned Gson 2.11.0.

Start with [handoff, tests and integration considerations](../docs/backend/SOURCE_HANDOFF.md).
Then read [API 2 integration contract](../docs/backend/COMPOSE_INTEGRATION.md),
[implementation/lifecycle](../docs/backend/PHASE2_IMPLEMENTATION.md) and
[IPC 1 wire protocol](../docs/backend/IPC_V1.md).
[Architecture/history](../docs/backend/ARCHITECTURE.md) preserves the Phase 1 design;
its original proposal is superseded where API 2 is explicitly implemented.
[Hardware evidence](../docs/backend/HD630_BENCHMARK.md) and
[moving 60-FPS validation](../docs/backend/MOVING_60FPS_VALIDATION.md) distinguish
preparation, automated tests and physical acceptance.

From the repository root, with the checksum-verified Gson 2.11.0 JAR available:

```sh
export DELOS_GSON_JAR=/path/to/gson-2.11.0.jar
linux-backend/tools/backend test
python3 -m unittest discover -s linux-backend/tools -p 'test_*.py' -v
linux-backend/tools/backend native-test /path/to/delos-stream-worker-ipc1
```

The standalone build requires JDK 17 with `jdk.net`; no Android SDK, Gradle or
Compose runtime. Native protocol tests need the separately built experimental
worker and take over 65 seconds. Do not point them at the protected original
worker. Build provenance/dependency checksums: [SOURCE](native/SOURCE.md).
The historical desktop adapter includes these same Java sources, but the API 2
client is not automatically wired to the GUI. Michal owns integration into his
rewritten engine; this branch does not merge it.

No binary, generated output, local profile or credentials are committed. Source
branch delivery is authorized; release publication and installation are not.
Preserve GPL-3.0 licensing, attribution and corresponding upstream notices.
