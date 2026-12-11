# HyperOS integration implementation status

Branch: `feat/hyperos-rear-ai-cards-native-ui-no-avatar`

Target app version: `0.9.212`

## Implemented in source

- Added a Smart Partner workbench entry to the personal-space drawer.
- Added a HyperCat card interchange package with a manifest, HTML entry, app-private storage, bundle import, and generated-card persistence.
- Added ZIP import limits and path traversal checks.
- Added a conservative generated HTML sanitizer with a restrictive offline Content Security Policy; scripts, active navigation, remote resources, and CSS resource loads are blocked.
- Added an isolated WebView preview for generated cards with JavaScript, file/content access, and network access disabled.
- Added deletion of HyperCat's private local card copy; it never removes a card installed in Xiaomi system UI. Imported MAML is not rendered in the preview.
- Connected the card-generation workflow to the currently configured inference model. The model is instructed to produce a self-contained 904x572-oriented HTML page.
- Added Root authorization probing only after an explicit user tap.
- Added Shizuku API/provider and permission request controls.
- Added a Shizuku UserService AIDL bridge and a narrowly allow-listed, read-only diagnostics API.
- Added Root and Shizuku diagnostics for MIUI properties, system package discovery, display service inspection, and Theme Manager card asset paths.
- Added secondary-display detection for the 904x572-class rear display.
- Started applying Android dynamic system color tokens across app surfaces.
- Removed the avatar profile card, avatar naming/editor screens, avatar interaction state/worker, Live2D renderer, renderer assets, and avatar-only notification listener.

## Not yet complete / release blockers

1. Xiaomi AI-generated application cards and Smart Partner cards may use distinct private package formats and registration contracts. The current `hypercat-smart-partner` package is an internal interchange format only; it is not yet a Xiaomi-installable package.
2. Existing Xiaomi Smart Partner cards are not yet enumerated/imported from the system registry. The diagnostics screen is intended to collect the exact package names, storage paths, manifests, and service contracts from the target device.
3. The actual Xiaomi card registration/install flow and launch lifecycle are not implemented yet.
4. The generated card runtime is not yet connected to HyperCat Agent. Current generated HTML is static and sandboxed; no arbitrary JavaScript or network execution is allowed.
5. The Smart Partner model prompt uses the active inference profile, but card editing/regeneration, action schema, Agent approval bridge, and lifecycle events remain to be implemented.
6. HyperOS styling has begun with dynamic colors and a shared Material 3 scheme. A complete page-by-page audit of spacing, iconography, dialogs, list rows, and interaction patterns is still required.
7. No Xiaomi 17 Pro / 17 Pro Max hardware validation has been performed in this branch. The device diagnostics must be run on the actual target phone before claiming system integration.

## Device validation needed

On Xiaomi 17 Pro / 17 Pro Max, grant either Root or Shizuku in the Smart Partner center and run:
- Scan system packages
- Read HyperOS version
- Read Display service
- Scan Theme Manager card asset paths

Save the diagnostic output with device model, HyperOS build, Android version, and Theme Manager / SubScreen Center app versions. Use this to implement the Xiaomi-specific import, registration, and Smart Partner bridge adapters. Do not copy undocumented broadcasts or report success until the system itself lists and launches the card on the rear display.
