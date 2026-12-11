# HyperOS 4.0.10 Smart Partner registration findings

This note is based on the device diagnostic report generated on 2026-12-11 for Xiaomi 25098PN5AC / HyperOS OS4.0.10.0.XBLCNXM / Android 17 (API 37). It records observed structures only; it is not a claim that third-party registration is supported.

## Confirmed system components

- Package: `com.xiaomi.subscreencenter`
- Version observed: `RELEASE-1.0.2611061453`, versionCode `426110614`, targetSdk 37.
- `SubScreenService` is exported through action `com.xiaomi.subscreencenter.service.SubScreenService`, but requires `com.xiaomi.subscreencenter.SubScreenService.BIND_SERVICE`.
- The permission is declared with protection level `signature`; a normal HyperCat APK cannot assume it can bind.
- The package exposes `com.xiaomi.subscreencenter.settings.SubScreenAppProvider` and `.settings.AppCardListActivity`. Provider query/mutation contract remains unknown.

## Observed registration files

- `/data/system/theme_magic/users/0/subscreencenter/config/widget.json`
- `/data/system/theme_magic/users/0/subscreencenter/config/appInfo.json`

The `widget.json` sample is a JSON array. Existing AI companion entries have these fields:

- top level: `id` (integer), `type` (observed 0), `changed` (boolean), `extra` (object), `nfc` (boolean), `path`, `configPath`.
- `extra`: `snapshotPath`, `supportAon`, `metaPath`, `title`, `mtzSnapshotPath`, `mrmSnapshotPath`, `resName`.
- observed AI companion title: `ai-mate`; resource name: `智能伙伴`.
- observed paths point to `/data/system/theme_magic/users/0/rearScreen/...` and `/data/system/theme/rearScreenWhite/...`.

The `appInfo.json` sample is a JSON array for standard app cards. It includes `resId`, localized `appName` (a JSON-encoded string), `mtzPath`, `bindApp`, `appIconPath`, `previewLightPath`, `previewDarkPath`, `isGame`, `isPreset`, and `appCardType`. It is not interchangeable with the AI companion `widget.json` entries.

## Observed AI companion import package

Two real samples exist under:

- `/storage/emulated/0/Android/data/com.android.thememanager/files/MIUI/.ai_companion/tasks/<id>.mtz`
- extracted resources under `.../MIUI/.ai_companion/maml/<id>/`

The sample `.mtz` ZIP contains:

- `rearscreen` (an inner ZIP/MAML resource archive)
- `description.xml`
- `preview/preview_rearscreen_0.png`
- `preview/preview_rearscreen_dark_0.png`

The extracted MAML directory contains:

- `description.xml`
- `editConfig`
- `rearscreen`
- `preview/`

The observed AI companion `description.xml` includes:

- `resourceType=rearscreen`
- `subResourceType=ai-mate`
- `aiCompanionType=3`
- `isSingleAdditionAllowed=1`
- `editable=true`
- `frame=60`
- localized title/description metadata.

Observed `editConfig` structure:

```json
{
  "animationSaveConfig": {
    "displayScale": 0.8667,
    "name": "aniVar",
    "rotation": 0.0,
    "scaleX": 0.0,
    "scaleY": 0.0,
    "x": 0.0,
    "y": 0.0
  },
  "textConfig": {
    "nickname": "皮卡丘",
    "userAddress": "主人",
    "persona": "喜欢陪你聊天和卖萌",
    "intentvoiceId": "S_mS9nRXnR1"
  }
}
```

The inner `rearscreen` archive contains localized `strings/*.xml` and numbered WebP resources under `assets/aura/aperture/` and `assets/aura/thinking/`. The observed samples do not include a generic HTML entrypoint.

## What remains unverified

- The binary/container formats and generation rules for `.mrc` and `.mrm` were not captured by the report.
- No verified Theme Manager import intent or task-processing API was captured.
- The system service's Binder interface is signature-protected.
- The exact `SubScreenAppProvider` query schema and write contract are unknown.
- It is not safe to append guessed records to `widget.json`, synthesize `.mrm` files, or write system directories based only on the observed JSON sample.

## Implementation decision

1. Keep media creation and local card storage usable independently.
2. Preserve the real two-stage image -> image-to-video generation pipeline.
3. Use the observed package layout to validate/import genuine Xiaomi AI companion samples.
4. Implement Xiaomi registration only after the MRC/MRM generation path or a supported Theme Manager import action is verified. Any future system write must stage, back up, validate, atomically replace, and support rollback.
