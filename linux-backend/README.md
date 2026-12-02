# DELOS Linux backend

GUI-independent Java 17 control plane, proposed API major 1. The native Moonlight
worker retains all media processing. This module introduces no third-party dependencies.

- [Architecture and rollback](../docs/backend/ARCHITECTURE.md)
- [Interface and proposed IPC](../docs/backend/INTERFACE_V1.md)
- [Standalone client and benchmarks](../docs/backend/BENCHMARKS.md)
- [GUI developer integration draft](../docs/backend/COMPOSE_INTEGRATION.md)
- [Phase 2 implementation plan](../docs/backend/PHASE2_PLAN.md)
- [Interface review](../docs/backend/INTERFACE_REVIEW.md)
- [Physical HD 630 procedure](../docs/backend/HD630_BENCHMARK.md)
- [Hardware matrix](../docs/backend/HARDWARE.md)

Run `tools/backend test` from this directory, or `linux-backend/tools/backend test`
from the repository root. Client usage: `tools/backend help`. Desktop compilation
includes these same Java sources; the standalone build does not load Compose.

Licensed under the repository's GPL-3.0 terms; additions carry GPL-3.0-or-later
SPDX notices. Preserve upstream component notices and corresponding sources.
