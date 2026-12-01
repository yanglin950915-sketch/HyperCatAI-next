# HyperCat AI Cloud Avatar Modeling Service

> **Status: deferred.** The current product direction prioritizes the built-in local wardrobe/dress-up system. This cloud GPU architecture is retained only as a future optional advanced feature; no provider is deployed, no image upload is enabled, and no paid resource is created by this document.


## Decision

Use a separately deployed cloud modeling service. The Android APK must not contain GPU runtimes, provider secrets, RunPod credentials, or model weights.

- Modeling engine candidate: [Pygmalion Studio](https://github.com/mw2wbyys6t-sudo/live2d-auto-pipeline), pinned initially to upstream commit `73348712abc310d3897878a2623e4eca89c616eb`.
- GPU execution: RunPod Serverless Flex workers (scale to zero; initial maximum concurrency 1).
- CPU/API gateway and temporary object storage: Cloudflare Worker + D1 + R2.
- Client: HyperCat AI Android app talks only to the gateway over HTTPS.

This is a candidate integration, not a claim that the upstream pipeline has already passed HyperCat's end-to-end model tests.

## User flow

1. User chooses one PNG/JPG/WebP image and explicitly confirms cloud processing.
2. Android uploads the image to the gateway over HTTPS.
3. Gateway writes the source image to a private, temporary R2 object and submits a RunPod job containing only a short-lived, one-use source URL and a one-use result-upload URL.
4. GPU worker downloads the source, runs semantic segmentation, occlusion/layer preparation, rigging, MOC3 compilation and runtime-package validation.
5. Worker uploads the complete model ZIP to private R2. The worker's local temporary directory is removed in a `finally` block.
6. Gateway deletes the source image as soon as the worker has fetched it and reports job status to the app.
7. Android downloads the model ZIP, validates it with the existing `Live2DModelPackageImporter`, and shows a real Cubism preview.
8. User chooses **Apply** or **Discard**. Apply selects the new model; Discard deletes the staged local model.
9. The server deletes the result object after successful download, with a short TTL cleanup as a fallback for abandoned jobs.

The original image and intermediate layer files are never kept as a user library. The generated model is retained only long enough for the user to download it.

## Gateway API contract

All public routes require `Authorization: Bearer <device-token>`. The RunPod API key, endpoint ID, R2 binding and internal one-use tokens remain server-side.

- `POST /v1/avatar-jobs` — multipart `image` and optional `display_name`; returns `job_id`.
- `GET /v1/avatar-jobs/{job_id}` — returns `queued | processing | completed | failed | expired`, progress/message and whether a result is ready.
- `GET /v1/avatar-jobs/{job_id}/result` — streams the ZIP after completion; deletes the result object after a successful transfer.
- `DELETE /v1/avatar-jobs/{job_id}` — requests cancellation and removes any not-yet-consumed source object.

The gateway must reject unsupported MIME types, oversized images, invalid job IDs, expired tokens and cross-user job access. It must never return provider credentials or internal storage keys.

## Privacy and retention

- Source upload: private object, random key, one-use worker URL.
- Source deletion: immediately after worker download; also swept on failed/abandoned jobs.
- Worker intermediates: isolated per-job temporary directory, removed in `finally` on success and failure.
- Generated ZIP: private object, deleted after successful download; hard TTL fallback of 24 hours.
- Logs: job ID, stage, timings and sanitized error category only. Never log image bytes, signed URLs, API tokens or user prompts containing personal information.
- Storage bucket: private; no public listing or public object URLs.
- No image is used for training by HyperCat's own service. The upstream engine and any external model-hosting provider must be reviewed separately before production use.

## GPU and cost controls

Start with one Flex worker, zero minimum workers, one maximum worker and a short idle timeout. Set a hard execution timeout and a RunPod account spend limit. GPU selection should start with a 24 GB class for the segmentation/rigging test; adjust only after measuring real peak VRAM and wall time. RunPod charges for worker startup, execution and billed idle time; scale-to-zero stops compute charges after the worker shuts down, but storage and other platform services may still incur separate charges.

Do not publish a per-model fixed price until a representative set of images has been tested and the actual worker time has been measured.

## License gate

Pygmalion Studio declares AGPL-3.0 for open-source use and a separate commercial authorization route. If this engine is used as a network service, the deployed modified source must be offered to remote users as required by AGPL-3.0 §13. HyperCat's service source must therefore remain publicly available with the service. Any closed/commercial use must be cleared with the upstream copyright holder first.

The upstream NOTICE also identifies Live2D Cubism Core as proprietary and subject to separate Live2D terms. The cloud worker should use the upstream model compiler path and must not bundle or redistribute Cubism Core unless separately authorized. The Android app's existing Cubism runtime licensing remains a separate concern.

## Acceptance gates

A job is not marked completed merely because the worker produced a ZIP.

1. Source and intermediate cleanup is verified on both success and failure.
2. ZIP passes the existing secure package importer.
3. Exactly one model entry exists and all referenced MOC3, textures, physics and motion files are present.
4. The model loads in HyperCat's Cubism Web Runtime without errors.
5. Blink, mouth, head parameters and physics are visually checked; missing or invalid behavior is reported honestly.
6. Only then is the result offered for Apply.

## Deployment prerequisites

Deployment requires the owner's own RunPod and Cloudflare accounts. Add secrets in the hosting dashboards/GitHub Actions only; never paste them into chat or commit them:

- RunPod: API key and Serverless endpoint ID.
- Cloudflare: account, Worker deployment token, D1 database and private R2 bucket.
- HyperCat gateway: a rotatable device access token.

No paid cloud resource is created by this repository change. The service is not live until the owner deploys it and supplies the gateway URL/token in the app.

## Current status

Architecture and upstream/license review completed. Cloud worker, gateway, Android upload/poll/download integration, deployment and device validation remain implementation tasks. This document does not claim that cloud generation is already available.
