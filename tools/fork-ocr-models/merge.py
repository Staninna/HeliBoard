# SPDX-License-Identifier: GPL-3.0-only
# Fork: merges fixed-shape LiteRT models of one network into a single file, one subgraph and one
# signature per shape, with the weights stored once.
# usage: merge.py <dir with onnx2tf's schema_generated.py> <out.tflite> <key>=<model.tflite> ...
import hashlib
import os
import sys

sys.path.insert(0, sys.argv[1])
import flatbuffers  # noqa: E402
import schema_generated as s  # noqa: E402


def main():
    out = sys.argv[2]
    merged = None
    buffers = {}
    codes = {}
    for arg in sys.argv[3:]:
        key, path = arg.split('=', 1)
        m = s.ModelT.InitFromObj(s.Model.GetRootAsModel(open(path, 'rb').read(), 0))
        assert len(m.subgraphs) == 1 and len(m.signatureDefs) == 1, f'{path}: expected one subgraph and one signature'
        if merged is None:
            merged = s.ModelT()
            merged.version = m.version
            merged.description = m.description
            merged.buffers = [s.BufferT()]  # buffer 0 is the empty sentinel
            merged.operatorCodes, merged.subgraphs, merged.signatureDefs = [], [], []
        buffer_map = {0: 0}
        for i, b in enumerate(m.buffers[1:], 1):
            data = bytes(b.data) if b.data is not None else b''
            # weights are shared by content; empty buffers (activations) stay one per tensor
            h = hashlib.sha256(data).hexdigest() if data else f'{key}-{i}'
            if h not in buffers:
                nb = s.BufferT()
                nb.data = b.data
                buffers[h] = len(merged.buffers)
                merged.buffers.append(nb)
            buffer_map[i] = buffers[h]
        code_map = {}
        for i, c in enumerate(m.operatorCodes):
            k = (c.builtinCode, c.deprecatedBuiltinCode, c.customCode, c.version)
            if k not in codes:
                codes[k] = len(merged.operatorCodes)
                merged.operatorCodes.append(c)
            code_map[i] = codes[k]
        g = m.subgraphs[0]
        for t in g.tensors:
            t.buffer = buffer_map[t.buffer]
        for op in g.operators:
            op.opcodeIndex = code_map[op.opcodeIndex]
        g.name = key
        sig = m.signatureDefs[0]
        sig.signatureKey = key
        sig.subgraphIndex = len(merged.subgraphs)
        merged.subgraphs.append(g)
        merged.signatureDefs.append(sig)
    b = flatbuffers.Builder(1 << 20)
    b.Finish(merged.Pack(b), file_identifier=b'TFL3')
    open(out, 'wb').write(b.Output())
    print(f'{out}: {os.path.getsize(out)} bytes, {len(merged.subgraphs)} signatures')


main()
