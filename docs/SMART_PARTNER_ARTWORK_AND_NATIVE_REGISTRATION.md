# Smart Partner artwork generation and native rear-screen registration

Status: implementation kickoff, 2026-12-11
Target branch: feat/hyperos-rear-ai-cards-native-ui-no-avatar

## Product behavior

The Smart Partner authoring flow is a two-stage creative pipeline, separate from the rear-screen installation pipeline:

1. **Character artwork**: choose an image or generate a new character image from a prompt. Preserve the source image and generated variants as editable assets in the card project.
2. **Motion generation**: send the selected character image plus a motion prompt to an image-to-video / image-to-animation provider. Save the returned animation (or provider-supported frame sequence) as a separate asset. Do not label CSS-only transforms as AI-generated motion.
3. **Preview and export**: preview the still character and the motion result independently; preserve source, output, prompt, provider/model, dimensions, duration, and generation metadata.
4. **Package adapter**: compile assets into a target-specific card package only after the actual Xiaomi runtime format is identified.

## Provider architecture

- Define independent CharacterImageProvider and CharacterMotionProvider contracts. Image generation and image-to-video are not interchangeable with a vision/chat endpoint.
- Provider credentials belong in encrypted app storage; never put keys in source or card packages.
- Provider endpoints, model IDs, request schemas, polling, download URLs, and content limits must be explicit per adapter. Do not assume all vendors expose an OpenAI-compatible image/video API.
- Keep a local-only preview fallback, but clearly distinguish it from generated artwork or generated motion.
- Importing a user-selected image is supported as a source asset; it is not itself image generation.

## Xiaomi native registration track

Current confirmed observations from the Xiaomi 17 Pro HyperOS 4.0.10 device report:
- Smart Partner MTZ contains .ai_companion/maml/<resource-id>/description.xml, editConfig, and rearscreen.
- description.xml reports subResourceType=ai-mate; existing registration metadata was observed under /data/system/theme_magic/users/0/subscreencenter/config/appInfo.json and widget.json.
- Records include fields such as resName, title, path, configPath, metaPath, snapshotPath, and supportAon.
- .mrc, .mrm, and .mra formats and the supported write/registration contract remain unverified.
- com.xiaomi.subscreencenter.SubScreenService.BIND_SERVICE was observed as signature-level. An ordinary app cannot assume it can bind.

Implementation rules:
- Build a versioned registration adapter with explicit Root and Shizuku backends; no silent backend fallback.
- Start with read-only discovery and package validation, then implement staged writes only after the real on-device schema and rollback behavior are captured.
- Never edit system registration JSON based only on inferred field names. Never report installed/registered until the system catalog reflects the card and the rear-screen launcher can open it.
- Preserve a backup of every touched file, validate JSON/XML and asset paths, write to a temporary location, atomically replace where supported, and provide rollback.
- If system verification rejects a third-party package, report the exact rejection and leave the original catalog untouched.

## Milestones

### M1 — Artwork project model
- Add source/generated still-image assets and generation metadata to Smart Partner projects.
- Add provider interfaces for text-to-image and image-to-motion.
- Add import/preview of local image assets and independent still/motion previews.
- No fake image-to-video implementation.

### M2 — Motion generation
- Implement at least one real provider adapter after the user chooses/provides a supported provider and credentials.
- Handle asynchronous jobs, polling, download, cancellation, timeouts, and size limits.
- Verify the generated motion can be decoded and previewed on-device.

### M3 — Xiaomi registration discovery
- Capture current device catalog, package metadata, permissions, service descriptors, and a known-good system Smart Partner sample.
- Compare before/after catalog state from a manual system import to identify the exact registration delta.
- Verify whether Root or Shizuku can perform the required operation on the target build.

### M4 — Native package and registration
- Implement the exact observed package schema and device-version adapter.
- Stage, validate, register, verify, and rollback.
- Verify the card appears in Mi Enjoy / rear-screen card list and launches on display 1.

### M5 — End-to-end acceptance
- Create image -> generate motion -> preview -> package -> register -> launch -> verify touch/Agent bridge.
- Test interruption, duplicate IDs, permission denial, malformed assets, system update, and uninstall rollback.

## Release gates
- Never describe a still image, CSS transform, or frame loop as AI-generated motion.
- Never claim Xiaomi native registration before a successful on-device catalog/launcher verification.
- CI tests validate packaging and adapter logic only; physical HyperOS acceptance remains mandatory.