"""Inspect the pinned newgen6 release offline. Usage: python tools/check_newgen6.py PATH."""
import argparse
import hashlib
import io
import json
import math
import pickle
import struct
import zipfile
from collections import OrderedDict
from pathlib import Path

SHA256 = "9d33519bdf28179f4212340b27131018d2a18ded23d9a87f548e4e7e70b98474"


class FloatArray:
    def __setstate__(self, state):
        _, self.shape, _, fortran_order, self.data = state
        if fortran_order:
            raise ValueError("Unexpected normalization array order")


def record_tensor(storage, offset, shape, strides, *unused):
    return storage, offset, shape


class MetadataReader(pickle.Unpickler):
    # Rebuild inert metadata without importing NumPy or PyTorch pickle globals.
    allowed = {
        ("collections", "OrderedDict"): OrderedDict,
        ("torch", "FloatStorage"): object,
        ("torch._utils", "_rebuild_tensor_v2"): record_tensor,
        ("numpy", "ndarray"): object,
        ("numpy", "dtype"): lambda *args: InertDtype(),
        ("numpy._core.multiarray", "_reconstruct"): lambda *args: FloatArray(),
        ("_codecs", "encode"): lambda value, encoding: value.encode(encoding),
    }

    def find_class(self, module, name):
        if (module, name) not in self.allowed:
            raise pickle.UnpicklingError(f"Unexpected checkpoint global {module}.{name}")
        return self.allowed[module, name]

    def persistent_load(self, storage):
        return storage


class InertDtype:
    def __setstate__(self, state):
        pass


def finite_floats(data):
    return all(math.isfinite(value) for (value,) in struct.iter_unpack("<f", data))


def inspect(path):
    with path.open("rb") as file:
        digest = hashlib.file_digest(file, "sha256").hexdigest()
        if digest != SHA256:
            raise ValueError("SHA-256 does not match the published newgen6 checkpoint")
        file.seek(0)
        with zipfile.ZipFile(file) as archive:
            return inspect_archive(archive, digest)


def inspect_archive(archive, digest):
    metadata = next(name for name in archive.namelist() if name.endswith("/data.pkl"))
    root = metadata.rsplit("/", 1)[0]
    checkpoint = MetadataReader(io.BytesIO(archive.read(metadata))).load()
    config = checkpoint["config"]
    features = checkpoint["feature_names"]
    state = checkpoint["model_state"]
    width = config["feature_count"]
    if len(features) != width or len(set(features)) != width:
        raise ValueError("Inconsistent checkpoint feature names")

    for key in ("mean", "std"):
        array = checkpoint[key]
        if array.shape != (width,) or len(array.data) != 4 * width or not finite_floats(array.data):
            raise ValueError(f"Invalid normalization array: {key}")
    if any(value <= 0 for (value,) in struct.iter_unpack("<f", checkpoint["std"].data)):
        raise ValueError("Standard deviations must be positive")

    parameters = 0
    for name, (storage, offset, shape) in state.items():
        size = math.prod(shape)
        data = archive.read(f"{root}/data/{storage[2]}")
        if offset != 0 or storage[4] != size or len(data) != 4 * size or not finite_floats(data):
            raise ValueError(f"Invalid parameter tensor: {name}")
        parameters += size

    if state["seq_proj.weight"][2] != (config["d_model"], config["input_dim"]):
        raise ValueError("Input projection disagrees with checkpoint configuration")
    heads = {
        "softmax": config["softmax_heads"],
        "multiclass": config["multiclass_heads"],
        "sigmoid": config["sigmoid_heads"],
    }
    for group, names in heads.items():
        for name in names:
            prefix = f"{name}_h" if group == "softmax" else f"{group}_h.{name}"
            if f"{prefix}.weight" not in state or f"{prefix}.bias" not in state:
                raise ValueError(f"Missing head parameters: {name}")

    return {
        "sha256": digest,
        "parameter_count": parameters,
        "architecture": config["arch"],
        "sequence_length": config["seq_len"],
        "projection_width": config["input_dim"],
        "feature_names": features,
        "heads": heads,
        "inference_ready": False,
        "missing_reference": [
            "Raw telemetry definitions and expansion from 78 features to 156 inputs",
            "Original forward pass and reference input/output fixture",
        ],
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("checkpoint", type=Path)
    args = parser.parse_args()
    try:
        report = inspect(args.checkpoint)
    except (OSError, ValueError, KeyError, pickle.UnpicklingError, zipfile.BadZipFile) as error:
        parser.exit(1, f"{error}\n")
    print(json.dumps(report, indent=2))


if __name__ == "__main__":
    main()
