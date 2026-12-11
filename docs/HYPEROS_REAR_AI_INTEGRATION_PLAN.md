# HyperOS Native UI + Mi Enjoy Rear Display AI Integration

## Scope

This workstream has three deliverables:

1. Bring the app's navigation, settings pages, controls, dialogs, icons, typography, spacing, and surfaces into a consistent HyperOS system-app visual language. Prefer existing Xiaomi/HyperOS-compatible resources and Android platform behavior; do not imitate private system assets by copying proprietary binaries.
2. Integrate HyperCat Agent with the Xiaomi Mi Enjoy rear display on supported Xiaomi 17 Pro / 17 Pro Max devices. Support two privileged execution backends: direct Root (su) and Shizuku (user-authorized Binder service). The app must detect capabilities and expose a clear permission/diagnostics state.
3. Remove HyperCat's virtual-avatar/portrait feature from the product: avatar selection, avatar settings, avatar interaction UI, avatar profile/portrait controls, Live2D renderer entry points, and avatar-only assets/dependencies where no longer referenced. Preserve ordinary account/app identity icons only when they are not avatar features.

## Rear display architecture

### Capability layer

- Define a capability probe with independent states for device model, rear display presence, system package/version, Root availability, Shizuku availability, and each integration operation.
- Use a backend interface for privileged operations. Root backend executes narrowly-scoped, argument-validated commands through su. Shizuku backend uses a dedicated UserService/AIDL bridge and must never silently fall back to Root.
- Keep all privileged operations behind an explicit user action and report the exact permission/backend used.
- No bootloader unlock, boot image patching, or hidden system-state spoofing is required.

### AI-generated application cards

- Treat a card as a packaged, interactive rear-display web application, not as a normal MAML widget.
- Build a card authoring/export pipeline with manifest validation, HTML/CSS/JS asset validation, package identity, preview metadata, and installation/import diagnostics.
- Discover the exact package format, import contract, storage location, signing/verification behavior, and registration API from the installed Theme Manager / SubScreen Center versions on the target device before implementing writes.
- Use supported system registration APIs when available. Where the system only offers a user-mediated import flow, open that flow and let the user confirm; do not claim silent installation.
- Keep the card runtime sandboxed and restrict bridge methods to the minimum required for Agent messaging.

### Smart Partner

- Treat Smart Partner as a separate system capability from the AI-generated card runtime.
- Identify the installed system AI/assistant service package, Binder/AIDL or Intent contract, required permissions, and supported event/result protocol on the target HyperOS build.
- Implement an adapter only after the contract is verified on-device. It should send user-approved prompts/actions to the system service and return structured progress/result events to HyperCat Agent.
- Do not emulate the system assistant by fabricating undocumented broadcasts or assuming a package/class name.
- If a system service is unavailable, expose a clear unsupported state while keeping AI-generated card creation/import independently usable.

### Verification matrix

Test each operation independently on Xiaomi 17 Pro and 17 Pro Max:
- Root available, Shizuku unavailable.
- Shizuku available, Root unavailable.
- Both available (Root takes precedence only when user selects it).
- Neither available (diagnostics/read-only state).
- Theme Manager and SubScreen Center versions with/without the target AI-card and Smart Partner components.
- Reboot, app upgrade, permission revocation, and failed import recovery.

## HyperOS-style UI

- Establish a shared design system: system-like page title hierarchy, list rows, grouped settings sections, switch rows, radio/select dialogs, bottom sheets, icon sizes, corner radii, divider insets, and light/dark color tokens.
- Prefer native Android/Compose controls and dynamic system colors where compatible; avoid hard-coded imitation colors.
- Audit every screen, including model/provider settings, Mihomo proxy, memory, knowledge, Skills, permissions, and diagnostics.
- Ensure touch targets, accessibility labels, contrast, and dark mode remain correct.

## Avatar removal

- Remove avatar-related navigation, settings, selectors, profile portrait controls, avatar gestures/actions, Live2D view hosts, avatar state stores, and unused avatar-only resources.
- Remove obsolete avatar dependencies and license/notice entries only after checking whether each asset is referenced elsewhere.
- Replace avatar-dependent empty/profile UI with a neutral HyperCat app identity mark; do not add another character or portrait feature.
- Update CI assertions that currently require Live2D/avatar catalog presence. Add negative assertions that avatar settings, renderer entry points, and avatar-only dependencies are absent.
- Keep Agent conversation, voice, TTS, and other non-avatar capabilities intact.

## Release gates

- No release claim of Smart Partner support until a real device test confirms request, progress callback, response, and error handling.
- No release claim of AI-card support until a generated card can be imported, listed by the system, launched on the rear display, and interact with the HyperCat Agent bridge.
- CI success is not a substitute for Xiaomi 17 Pro / 17 Pro Max hardware validation.


## Smart Partner card ecosystem (expanded requirement)

Smart Partner must support both importing existing Xiaomi cards and creating original HyperCat cards.

### A. Import and connect existing cards

- Provide a card library/import screen that can discover or import cards already registered in Mi Enjoy / rear-display system storage, subject to the actual system contract and user authorization.
- Support card metadata inspection, preview, enable/disable, update, remove-from-HyperCat, and safe export where the platform permits.
- Distinguish a card merely visible to the system from a card whose interaction bridge is connected to HyperCat Agent.
- For compatible existing cards, bind supported card events/actions to Agent capabilities through a versioned, permission-scoped bridge.
- Preserve cards' original UI and behavior. Do not rewrite or silently replace a user's existing card.
- If a card format is unsupported or protected by system verification, explain the limitation and offer the supported user-mediated import route.

### B. Generate new Smart Partner cards

- Add an Agent-driven "Create Smart Partner" workflow. The user describes the desired companion/card in natural language; Agent produces a structured card specification, then generates the UI package and interaction manifest.
- Generated cards can define title, icon, theme, layout, supported rear-display sizes, states, touch/hold/swipe actions, voice entry where supported, loading/error/empty states, and Agent tool bindings.
- Include preview, iterative natural-language editing, validation, package export, import/registration, and lifecycle management.
- Generated card logic must call Agent through a narrow, versioned bridge. Tool execution requiring sensitive or destructive actions must retain existing Agent approval gates.
- Support offline/local templates and online model generation; card generation must not require a specific avatar or portrait.
- Store source/specification separately from built package so users can edit and regenerate cards later.
- Provide compatibility checks against the actual installed HyperOS / Mi Enjoy / SubScreen Center version before packaging or deployment.

### C. Card runtime and security

- Use a sandboxed runtime with an explicit capability manifest. Default-deny filesystem, network, microphone, location, and cross-app access unless the card genuinely needs a capability and the user grants it.
- Validate package paths, asset sizes, manifest schema, script origins, and bridge method names. Reject traversal paths, executable payloads outside the supported runtime, and undeclared capabilities.
- Keep card identity, version, source, permissions, and install/update state auditable.
- Do not assume that AI-generated app cards and Smart Partner cards share one package format. Implement separate adapters if device inspection confirms distinct registration/runtime contracts.

### D. Acceptance tests

- Import an existing compatible system Smart Partner card, launch it on the rear display, and verify its original interactions remain intact.
- Connect at least one existing card interaction to HyperCat Agent and verify structured request/result delivery.
- Generate a new card from a natural-language request, preview it, revise it, export/import it, register it with the system, and launch it on the rear display.
- Verify permission denial, unsupported card format, invalid package, interrupted installation, app restart, and system update recovery.
