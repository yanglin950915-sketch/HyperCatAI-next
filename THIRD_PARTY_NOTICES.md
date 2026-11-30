# Third-party component notices

HyperCat AI includes or adapts the following components for its optional Live2D renderer. Their licenses remain separate from HyperCat AI's own source license.

## PixiJS 6.5.10

- File: `rearscreen/web/live2d/pixi.min.js`
- License: MIT
- Copyright: Mat Groves and PixiJS contributors
- License text: [LICENSES/MIT.txt](LICENSES/MIT.txt)

## pixi-live2d-display 0.4.0 (Cubism 4 build)

- File: `rearscreen/web/live2d/cubism4.min.js`
- License: MIT
- Copyright: Guan (guansss)
- License text: [LICENSES/MIT.txt](LICENSES/MIT.txt)

## Live2D Cubism Core (4.x)

- File: `rearscreen/web/live2d/live2dcubismcore.min.js`
- Copyright: Live2D Inc.
- License: Live2D Proprietary Software License Agreement; this is **not open-source software** and is not covered by the MIT license.
- The Core file is redistributed unchanged as Live2D-designated Redistributable Code. Retain its original banner and comply with the current [Live2D license agreement](https://www.live2d.com/eula/live2d-proprietary-software-license-agreement_en.html).
- License notice: [LICENSES/live2dcubismcore-Live2D-Proprietary.txt](LICENSES/live2dcubismcore-Live2D-Proprietary.txt)

## Adapted renderer source

- The Live2D WebView renderer in `rearscreen/web/live2d/render.html` is adapted from [SZTMBABY/virtual-companion](https://github.com/SZTMBABY/virtual-companion).
- Copyright (c) 2026 SZTMBABY; MIT license.
- Full notice: [LICENSES/virtual-companion-MIT.txt](LICENSES/virtual-companion-MIT.txt)

## Live2D Haru sample character

- Source: [Live2D Cubism official Haru sample](https://www.live2d.com/en/learn/sample/haru/) and the official [CubismWebSamples repository](https://github.com/Live2D/CubismWebSamples).
- Bundled source directory: `Samples/Resources/Haru`.
- Pinned upstream commit: `b1de66b0b1f1cb881d95fb6158622aeb6a2827bd`.
- The model is included as an official sample asset, not an original HyperCat AI illustration. Use is subject to the [Live2D Free Material License Agreement](https://www.live2d.com/eula/live2d-free-material-license-agreement_en.html) and [Live2D Cubism Sample Data Terms of Use](https://www.live2d.com/zh-CHS/learn/sample/model-terms/).
- Required copyright notice:
  > This content uses sample data owned and copyrighted by Live2D Inc. The sample data are utilized in accordance with terms and conditions set by Live2D Inc. This content itself is created at the author's sole discretion.
- Live2D's sample terms restrict inappropriate sexual, violent, or otherwise image-damaging uses. The character must not be presented in a way that conflicts with its official settings or terms.


## Additional Live2D sample characters

- Bundled sample directories from the same pinned upstream commit: `Samples/Resources/Hiyori`, `Mao`, `Natori`, and `Rice`.
- These are official Live2D sample materials, not original HyperCat AI illustrations. Each model remains subject to the [Live2D Free Material License Agreement](https://www.live2d.com/eula/live2d-free-material-license-agreement_en.html) and the [Cubism Sample Data Terms of Use](https://www.live2d.com/eula/live2d-sample-model-terms_en.html).
- The required Live2D copyright notice and character-use restrictions stated above apply to every bundled sample character.

## Publication reminder

Live2D's SDK publication licensing may apply when distributing an application that embeds Cubism Core. The appropriate plan depends on the application and distribution model; user-importable model functionality may require additional review. Check the current official [SDK publication license guidance](https://www.live2d.com/zh-CHS/sdk/license/) before public release.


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

The mihomo bridge is linked into the Android application through JNI. Its
upstream project states that the bridge and Mihomo are GPL-3.0 and that
downstream applications shipping the library are subject to GPL-3.0 obligations.
HyperCat AI currently has no top-level project license and includes separately
licensed third-party assets, including the Live2D Cubism Core proprietary
redistributable noted above. Do not publish or distribute an APK containing
this bridge until the project owner has reviewed compatibility of all bundled
components and selected a legally compatible distribution plan, or obtained
the necessary additional permissions. This notice is not legal advice and does
not itself relicense HyperCat AI or any third-party component.
