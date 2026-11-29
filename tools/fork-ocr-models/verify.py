# SPDX-License-Identifier: GPL-3.0-only
# Fork: checks every signature of a merged LiteRT model against the ONNX original on random input.
# A conversion can come out wrong for one shape only, so each one is checked.
# usage: verify.py <model.onnx> <merged.tflite>
import sys

import numpy as np
import onnxruntime as ort
from ai_edge_litert.interpreter import Interpreter


def shape_of(key):
    if key.startswith('h'):  # detector, "h960w1920"
        h, w = key[1:].split('w')
        return int(h), int(w)
    return 48, int(key[1:])  # recognizer, "w320"


def main():
    onnx = ort.InferenceSession(sys.argv[1])
    lite = Interpreter(model_path=sys.argv[2])
    rng = np.random.default_rng(0)
    bad = []
    for key in lite.get_signature_list():
        h, w = shape_of(key)
        x = rng.uniform(-1, 1, (1, 3, h, w)).astype(np.float32)
        want = onnx.run(None, {onnx.get_inputs()[0].name: x})[0]
        runner = lite.get_signature_runner(key)
        got = list(runner(**{list(runner.get_input_details())[0]: x.transpose(0, 2, 3, 1)}).values())[0]
        diff = float(np.abs(want.reshape(-1) - got.reshape(-1)).max())
        print(f'{key}: max difference {diff:.6f}')
        if diff > 1e-3:
            bad.append(key)
    if bad:
        sys.exit(f'{sys.argv[2]}: these shapes converted wrong: {", ".join(bad)}')


main()
