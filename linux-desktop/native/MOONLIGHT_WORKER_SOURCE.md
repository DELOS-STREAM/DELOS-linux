# Bundled Moonlight worker source provenance

The Preview 24 worker is built from Moonlight Qt 6.2.0, upstream commit
`de2467e433821664cdd2224aad8c89a625be1ad9`. Recursive source dependencies are
pinned by the Moonlight Qt submodule gitlinks: moonlight-common-c
`f900dd4767759c7b9d0e93bcea666b55c69ea62f`, ENet
`aca87840b57f045a1f7f9299e4b1b9b8e2a5e2f1`, nanors
`b1e3c22ca0cdc0bb83e3cd6ed1a2fc77869ed99a`, qmdnsengine
`920c097ffa742e2968290f15d4dde6693aec02e5`, and SDL GameControllerDB
`8d9fefd7b810f2541f78cc7a8ccbd185bc84c7a5`.

`moonlight-qt-delos-worker.patch` adds a hidden-window worker mode, returns
worker failures to DELOS through a diagnostic record, and brands the SDL stream
window for DELOS. The release source archive contains the full pinned source
tree, its recursive source dependencies, Moonlight's GPL-3.0 license and this
patch. Build requirements and commands are in the upstream README and
`native/build-moonlight-worker.sh`.
