#!/usr/bin/env python3
"""Export SamsungLabs Time-Aware AWB PyTorch state_dict to ordered float32 weights.

Upstream: https://github.com/SamsungLabs/time-aware-awb
Copyright (c) 2025 Samsung Electronics Co., Ltd.
License: CC BY-NC-SA 4.0 (see upstream LICENSE.md and THIRD_PARTY_NOTICES.md).
"""
from __future__ import annotations
import pathlib
import struct
import sys
import torch

ORDERED_TENSORS = [
    "_hist_net._conv1.weight", "_hist_net._conv1.bias",
    "_hist_net._conv2.weight", "_hist_net._conv2.bias",
    "_hist_net._conv3.weight", "_hist_net._conv3.bias",
    "_hist_net._fc.weight", "_hist_net._fc.bias",
    "_feature_to_latent.weight", "_feature_to_latent.bias",
    "_fc1.weight", "_fc1.bias",
    "_bn1.weight", "_bn1.bias", "_bn1.running_mean", "_bn1.running_var",
    "_fc2.weight", "_fc2.bias",
    "_fc3.weight", "_fc3.bias",
    "_fc4.weight", "_fc4.bias",
]

def main() -> int:
    if len(sys.argv) != 3:
        print("usage: export_time_aware_awb.py CHECKPOINT OUTPUT", file=sys.stderr)
        return 2
    source = pathlib.Path(sys.argv[1])
    output = pathlib.Path(sys.argv[2])
    checkpoint = torch.load(source, map_location="cpu", weights_only=True)
    if isinstance(checkpoint, dict) and "state_dict" in checkpoint:
        checkpoint = checkpoint["state_dict"]
    missing = [name for name in ORDERED_TENSORS if name not in checkpoint]
    if missing:
        raise RuntimeError(f"AWB checkpoint is missing tensors: {missing}")
    output.parent.mkdir(parents=True, exist_ok=True)
    count = 0
    with output.open("wb") as stream:
        for name in ORDERED_TENSORS:
            tensor = checkpoint[name].detach().to(device="cpu", dtype=torch.float32).contiguous()
            values = tensor.view(-1).tolist()
            stream.write(struct.pack("<" + "f" * len(values), *values))
            count += len(values)
    expected = 4898
    if count != expected:
        output.unlink(missing_ok=True)
        raise RuntimeError(f"Unexpected AWB parameter count: {count}; expected {expected}")
    print(f"Exported {count} float32 parameters to {output} ({output.stat().st_size} bytes)")
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
