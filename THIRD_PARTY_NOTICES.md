# Third-party notices

## Time-Aware Auto White Balance

The pretrained checkpoint at `app/src/main/assets/time_aware_awb/model-awb.pt` and the model architecture/feature-construction integration are derived from:

- Project: https://github.com/SamsungLabs/time-aware-awb
- Paper: *Time-Aware Auto White Balance in Mobile Photography*, ICCV 2025
- Copyright: Copyright (c) 2025 Samsung Electronics Co., Ltd.
- License: Creative Commons Attribution-NonCommercial-ShareAlike 4.0 International (CC BY-NC-SA 4.0). See the upstream `LICENSE.md`: https://github.com/SamsungLabs/time-aware-awb/blob/main/LICENSE.md
- Changes: The model is executed by a Kotlin CPU inference implementation in this app; the checkpoint is converted to a flat float32 asset at build time. Preview-image input and camera-control integration are adaptations for Camera-pro and are not the upstream Android implementation.

This notice is not legal advice. The upstream license restricts commercial use and requires attribution. Obtain separate permission from the rights holder before commercial distribution or use.

## EfficientDet-Lite0 object detector

- Project: https://huggingface.co/litert-community/MediaPipe-ObjectDetector-EfficientDet-Lite0
- Model: EfficientDet-Lite0 INT8, packaged as `tracking_models/efficientdet_lite0_int8.tflite`.
- License: Apache License 2.0 (see the upstream model repository).
- Use: on-demand object detection for the selected live-viewfinder tracking target. The model is bundled in the APK and does not download at runtime.

## PhotonCamera editor components

- Project: https://github.com/bjzhou/PhotonCamera
- License: Apache License 2.0 (see the repository root `LICENSE`).
- Adapted components: color recipe workspace, precision rulers and tool dock, palette workspace, color grading workspace, curve editor, and liquid-glass editor surface.
- Changes: integrated with Camera-pro's existing `ColorRecipeParams`, `EffectParams`, live preview, and video-brightness state. Camera capture code is not replaced by these UI components.
