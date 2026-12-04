# Experimental worker source provenance

Local experimental build explicitly authorized 2026-12-02. The protected Preview
26 worker (SHA256 620fec44fbd6494318ac10f6365e539d057a019386e3167bfdb8e3226f796f27)
and original checkout are not build outputs. Binary release publication is not authorized; the current source-only branch handoff
is described in [SOURCE_HANDOFF](../../docs/backend/SOURCE_HANDOFF.md).

Moonlight Qt 6.2.0: https://github.com/moonlight-stream/moonlight-qt
commit de2467e433821664cdd2224aad8c89a625be1ad9.
Recursive sources retained with upstream license/notice files:

| Component | Commit |
| --- | --- |
| moonlight-common-c | f900dd4767759c7b9d0e93bcea666b55c69ea62f |
| ENet | aca87840b57f045a1f7f9299e4b1b9b8e2a5e2f1 |
| nanors | b1e3c22ca0cdc0bb83e3cd6ed1a2fc77869ed99a |
| qmdnsengine | 920c097ffa742e2968290f15d4dde6693aec02e5 |
| SDL gamecontroller database | 8d9fefd7b810f2541f78cc7a8ccbd185bc84c7a5 |

Apply the existing `linux-desktop/native/moonlight-qt-delos-worker.patch`, then
`experimental-worker.patch`, then copy delosipc.cpp/h into app/. The builder
validates the pinned clean checkout and uses an independent copy, qmake release
with disable-prebuilts, and make -j1. The worker source package is fully patched,
contains recursive sources and can be rebuilt directly with qmake6/make -j1
without Git or the protected binary. Build flags/dependencies are bundled.
GPL-3.0 attribution and all upstream notices are preserved; Java DELOS sources
carry GPL-3.0-or-later identifiers. System libraries are dynamic dependencies.
No proprietary runtime/driver is included.

Standalone JSON dependency: Gson 2.11.0, Apache-2.0.
Jar SHA256 57928d6e5a6edeb2abd3770a8f95ba44dce45f3b23b7a9dc2b309c581552a78b.
Full official source archive:
https://github.com/google/gson/archive/refs/tags/gson-parent-2.11.0.tar.gz
SHA256 29eaca60adf107a057ed292e92eb0b01f2d569e858ecfb0306659841181c298f.
Jar/source licenses and corresponding sources accompany local artifacts.
