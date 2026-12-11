# HyperOS integration implementation status

Branch: `feat/hyperos-rear-ai-cards-native-ui-no-avatar`

Target app version: `0.9.214`

## Implemented in source

- Added a Smart Partner workbench entry to the personal-space drawer.
- Added a HyperCat card interchange package with a manifest, HTML entry, app-private storage, bundle import, and generated-card persistence.
- Added ZIP import limits and path traversal checks.
- Added a conservative generated HTML sanitizer with a restrictive offline Content Security Policy; scripts, active navigation, remote resources, and CSS resource loads are blocked.
- Added an isolated WebView preview for generated cards with JavaScript, file/content access, and network access disabled.
- Added deletion of HyperCat's private local card copy; it never removes a card installed in Xiaomi system UI. Imported MAML is not rendered in the preview.
- Added explicit package-format detection adapters for HyperCat interchange and legacy Xiaomi MAML; unknown packages are rejected rather than guessed.
- Added safe ZIP export of local card packages for backup and future format analysis.
- Added natural-language modification of generated cards by providing the previous HTML to the configured model; updates keep the card ID and increment the local version.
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
5. The Smart Partner model prompt and natural-language card regeneration use the active inference profile. Agent action schema, approval bridge, and lifecycle events remain to be implemented.
6. HyperOS styling has begun with dynamic colors and a shared Material 3 scheme. A complete page-by-page audit of spacing, iconography, dialogs, list rows, and interaction patterns is still required.
7. No Xiaomi 17 Pro / 17 Pro Max hardware validation has been performed in this branch. The device diagnostics must be run on the actual target phone before claiming system integration.

## Device validation needed

On Xiaomi 17 Pro / 17 Pro Max, grant either Root or Shizuku in the Smart Partner center and run:
- Scan system packages
- Read HyperOS version
- Read Display service
- Scan Theme Manager card asset paths

Save the diagnostic output with device model, HyperOS build, Android version, and Theme Manager / SubScreen Center app versions. Use this to implement the Xiaomi-specific import, registration, and Smart Partner bridge adapters. Do not copy undocumented broadcasts or report success until the system itself lists and launches the card on the rear display.


## Official Xiaomi platform research (2026-12-11)

- Xiaomi's official Xiaomi 18 Pro product page describes generative AI rear-screen applications created from text prompts, including utility and mini-game experiences. This confirms the user-facing capability, but does not publish a third-party package schema or registration API.
- Xiaomi's official AI-card showcase says its curated cards are accessed on Xiaomi 18 Pro through Mi Enjoy Rear Screen -> AI Generated Application Cards -> Featured. The showcase page is client-rendered and exposes no readable package schema in the public page text.
- Xiaomi HyperOS Developer Platform's Agent publishing guide explicitly says Agent apps created there are distributed only in Miclaw. It documents natural-language generation, editable Prompt/Config/Profile and Tools/Skill/Memory workspace, ZIP upload/download, preview, and review. This is a separate Agent distribution contract, not proof of rear-screen card compatibility.
- Therefore AI rear-screen application cards and Smart Partner/Agent packages remain separate adapters. Do not treat Miclaw Agent ZIP as a rear-screen card package, and do not invent Xiaomi registration APIs.
- Official references: https://www.mi.com/tw/product/xiaomi-18-pro/ ; https://m.mi.com/appcard ; https://dev.mi.com/xiaomihyperos/documentation/detail?pId=2305

- Xiaomi's official rear-seat entertainment-screen app publishing guide is for vehicle rear-seat display apps, not the phone's rear display; it is explicitly excluded as an integration contract: https://dev.mi.com/xiaomihyperos/documentation/detail?pId=2055
- See [REAR_CARD_FORMATS_AND_ADAPTERS.md](REAR_CARD_FORMATS_AND_ADAPTERS.md) for the current verified format boundary and evidence required before native installation.


## Deep rear-system diagnostics (added after device report review)

The Smart Partner center now includes an expanded, read-only probe set inspired by public Xiaomi rear-screen projects (OuterView, REAREye, Janus, and the rear-screen AppCard Preset project). It collects:

- Core package versions and package paths for SubScreen Center, Theme Manager, System UI, and Personal Assistant.
- Component/permission evidence from package-manager dumps for the two primary Xiaomi hosts.
- Binder service names related to rear display, theme, assistant, and widgets.
- Known rear-screen app-card resource locations, including the public-project-discovered preset catalog path `/system/media/rearscreen/appcard/default/rearScreen.json` and the product partition equivalent.
- Candidate card registry/index filenames such as `appInfo*.json`, without dumping their contents by default.
- Theme Manager app-scoped storage paths and the current dual-display state.

All commands are fixed allow-listed read-only probes; Shizuku does not expose a general shell API. Root and Shizuku execute the same probe IDs, with no silent fallback. A missing path is reported as missing or inaccessible rather than treated as proof that the feature does not exist.

Important evidence boundary: public community projects describe different generations and mechanisms. OuterView documents an AI-app host in Theme Manager; REAREye/Janus focus on LSPosed hooks and MAML Smart Assistant resources; the AppCard Preset project documents a preset catalog and appInfo registration behavior. These are investigative leads, not interchangeable APIs. HyperCat must verify each host method, Binder contract, registry mutation and read-back on the installed HyperOS build before enabling writes or claiming native installation.

The new diagnostics are intended to produce the next device report. They do not yet implement card installation, system registry mutation, LSPosed hooks, or Agent event bridging.
