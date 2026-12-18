# Third-party notices

## Time-Aware Auto White Balance

The pretrained checkpoint at `app/src/main/assets/time_aware_awb/model-awb.pt` and the model architecture/feature-construction integration are derived from:

- Project: https://github.com/SamsungLabs/time-aware-awb
- Paper: *Time-Aware Auto White Balance in Mobile Photography*, ICCV 2025
- Copyright: Copyright (c) 2025 Samsung Electronics Co., Ltd.
- License: Creative Commons Attribution-NonCommercial-ShareAlike 4.0 International (CC BY-NC-SA 4.0). See the upstream `LICENSE.md`: https://github.com/SamsungLabs/time-aware-awb/blob/main/LICENSE.md
- Changes: The model is executed by a Kotlin CPU inference implementation in this app; the checkpoint is converted to a flat float32 asset at build time. Preview-image input and camera-control integration are adaptations for Camera-pro and are not the upstream Android implementation.

This notice is not legal advice. The upstream license restricts commercial use and requires attribution. Obtain separate permission from the rights holder before commercial distribution or use.

## PhotonCamera editor components

- Project: https://github.com/bjzhou/PhotonCamera
- License: Apache License 2.0 (see the repository root `LICENSE`).
- Adapted components: color recipe workspace, precision rulers and tool dock, palette workspace, color grading workspace, curve editor, and liquid-glass editor surface.
- Changes: integrated with Camera-pro's existing `ColorRecipeParams`, `EffectParams`, live preview, and video-brightness state. Camera capture code is not replaced by these UI components.

## Cinematic video AI models

### Depth Anything V2 Small (TensorFlow Lite)

- Project: https://github.com/DepthAnything/Depth-Anything-V2
- Distribution: Qualcomm AI Hub, Depth Anything V2 Small TFLite export.
- License: MIT. See https://aihub.qualcomm.com/models/depth_anything_v2.
- Model input: 518 × 518; model is a relative-depth estimator, not a metric range sensor.
- The APK build verifies the packaged model using its pinned size and SHA-256 before adding it to generated Android assets.

### U²-NetP (TensorFlow Lite)

- Project: https://github.com/xuebinqin/U-2-Net
- Distribution: wasi-master/u2netp-tflite, an unmodified float32 TFLite export.
- License: Apache License 2.0. See https://huggingface.co/wasi-master/u2netp-tflite.
- Model input: 320 × 320 RGB; output is a salient-subject coverage mask. It is not a multi-class human-only or hair matting model.
- The APK build verifies the packaged model using its pinned size and SHA-256 before adding it to generated Android assets.

The model weights remain subject to their respective upstream licenses. This notice is not legal advice.


### MediaPipe Hair Segmenter

- Project: https://ai.google.dev/edge/mediapipe/solutions/vision/image_segmenter
- Model distribution: https://huggingface.co/litert-community/MediaPipe-ImageSegmenter-Hair
- License: Apache License 2.0.
- Output: background and hair confidence channels. Camera Pro uses the hair channel as a detail refinement on top of the separate salient-subject mask; it is not treated as a complete body/person mask.
- Runtime: MediaPipe ImageSegmenter VIDEO mode, which retains temporal state between guide frames.
- The APK build verifies the pinned model size and SHA-256 before packaging it as an Android asset.
