# Third-party component notices

## libmihomo-android v0.3.1

HyperCat AI's optional Clash/Mihomo feature pins the Android JNI bridge
`libmihomo-android v0.3.1`, bundling Mihomo `v1.19.28`.

- Upstream bridge: https://github.com/oviron/libmihomo-android/tree/v0.3.1
- Upstream Mihomo: https://github.com/MetaCubeX/mihomo
- Release AAR: https://github.com/oviron/libmihomo-android/releases/download/v0.3.1/libmihomo-android-v0.3.1.aar
- SHA-256: `cd3dfb461d2ae46666260b38048b77a272aa58cae33db22a374b57308bab69ef`
- License: GNU General Public License v3.0 (GPL-3.0); see [LICENSES/GPL-3.0.txt](LICENSES/GPL-3.0.txt).

The AAR is downloaded during Gradle build and checksum-verified. Its source,
build scripts, and corresponding upstream Mihomo source are available from the
repositories linked above.

## Distribution / licensing review required

The Mihomo bridge is linked into the Android application through JNI. Its
upstream project states that the bridge and Mihomo are GPL-3.0 and that
downstream applications shipping the library are subject to GPL-3.0 obligations.
HyperCat AI currently has no top-level project license. Do not publish or
distribute an APK containing this bridge until the project owner has reviewed
the applicable obligations and selected a legally compatible distribution plan,
or obtained the necessary additional permissions. This notice is not legal
advice and does not itself relicense HyperCat AI or any third-party component.
