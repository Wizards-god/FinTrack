# Rules for shrinking the release build.
#
# FinTrack reads its database with kotlinx.serialization. The library ships its own keep rules,
# so nothing needs adding for it. Anything the app needs kept by name goes below.
