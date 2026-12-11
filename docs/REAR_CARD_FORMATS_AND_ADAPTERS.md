# Rear-screen card package formats and adapter boundaries

Last reviewed: 2026-12-11

## Confirmed from Xiaomi public sources

1. Xiaomi's official Xiaomi 18 Pro product page describes generative AI applications for the rear display. Users can turn text prompts into personal rear-screen apps, including utilities and mini-games. This is a user-facing capability description; it does not publish a third-party ZIP schema, manifest contract, registration API, or compatibility promise for Xiaomi 17 Pro.
   - https://www.mi.com/tw/product/xiaomi-18-pro/
   - https://m.mi.com/appcard
2. Xiaomi's official AI-card showcase says the curated cards are accessed on Xiaomi 18 Pro via Mi Enjoy Rear Screen -> AI Generated Application Cards -> Featured.
3. Xiaomi's HyperOS Agent publishing guide says Agent applications created in that workflow are distributed only in Miclaw. It documents Agent workspace editing and ZIP upload/download, but this is not evidence that the ZIP is a rear-screen card package.
   - https://dev.mi.com/xiaomihyperos/documentation/detail?pId=2305
4. Xiaomi's “Rear Entertainment Screen App Publishing Guide” concerns vehicle rear-seat entertainment screen applications distributed through the car-app developer flow. It is not a phone rear-display application-card API and must not be used as one.
   - https://dev.mi.com/xiaomihyperos/documentation/detail?pId=2055

## Adapter policy

- `HYPERCAT_INTERCHANGE`: HyperCat's own documented `card.json` + `index.html` package. It is a local interchange format only.
- `XIAOMI_MAML_LEGACY`: legacy `.rearscreen`/MAML package marker (`manifest.xml` + `var_config.xml`). Import is for inspection and local preservation; it does not register the card with HyperOS.
- Xiaomi's newer AI-generated rear application-card format: **unknown / not implemented** until a genuine package sample or official schema is obtained.
- Smart Partner Agent packages: keep separate from rear application cards. Miclaw Agent ZIP is not imported as a rear-screen card.
- Do not infer private Xiaomi package names, services, intents, broadcasts, Binder interfaces, or registration APIs from product marketing pages.

## Current app behavior

- Detects HyperCat interchange and legacy MAML packages through explicit adapters.
- Generates separate HyperCat card kinds for AI applications and Smart Partner cards, but does not claim either is a Xiaomi-native package.
- Supports safe preview of generated HTML with JavaScript, file access, and network access disabled.
- Supports natural-language regeneration of an existing generated card, keeping its local ID and incrementing its version.
- Exports a local ZIP for backup and later format analysis.
- Does not claim system registration or back-screen execution.

## Required evidence before native installation

1. A user-provided/exported sample package from the target Xiaomi 18 Pro AI application-card feature, or an official package specification.
2. A Xiaomi 17 Pro / target HyperOS system diagnostic report identifying the actual card manager package/service and supported operations.
3. A verified permission path for each backend (Root and Shizuku) and a rollback procedure.
4. A real-device acceptance test proving import, registration, launch, touch event delivery, and uninstall/rollback.

Until these conditions are met, the app must remain in local-draft/import/preview/export mode and clearly label system registration as unavailable.
