#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-only
# Fork: builds the Scan text OCR models in app/src/main/assets/fork_ocr from PaddleOCR's PP-OCRv5
# models (Apache-2.0), as published in ONNX form by RapidOCR. Each network is converted to LiteRT at a
# few fixed shapes, every shape is checked against the ONNX original, and the shapes are merged into one
# file with the weights stored once. Needs python3 (3.12) and about 3 GB of disk for the converters.
set -euo pipefail

here="$(cd "$(dirname "$0")" && pwd)"
assets="$here/../../app/src/main/assets/fork_ocr"
work="${WORK:-$(mktemp -d)}"
base=https://www.modelscope.cn/models/RapidAI/RapidOCR/resolve/v3.10.0/onnx/PP-OCRv5

DET=ch_PP-OCRv5_det_mobile
REC=latin_PP-OCRv5_rec_mobile
DET_SHAPES="960x960 960x1440 960x1920 1440x960 1920x960" # height x width; the photo picks the closest
REC_WIDTHS="160 320 640 960 1536 2560"                    # a line goes to the narrowest that holds it

echo "working in $work"
cd "$work"
if [ ! -x venv/bin/python ]; then
  python3 -m venv venv
  venv/bin/pip install -q -r "$here/requirements.txt"
fi
py=venv/bin/python

curl -sSfL -o "$DET.onnx" "$base/det/$DET.onnx"
curl -sSfL -o "$REC.onnx" "$base/rec/$REC.onnx"
sha256sum -c "$here/models.sha256"

convert() { # onnx, output name, input shape
  venv/bin/onnxsim "$1" "sim_$2.onnx" --overwrite-input-shape "x:$3" > /dev/null
  venv/bin/onnx2tf -i "sim_$2.onnx" -o "out_$2" -n > "out_$2.log" 2>&1
  echo "out_$2/sim_$2_float32.tflite"
}

parts=()
for s in $DET_SHAPES; do
  h=${s%x*}; w=${s#*x}
  parts+=("h${h}w${w}=$(convert "$DET.onnx" "det_h${h}w${w}" "1,3,$h,$w")")
done
schema="$(dirname "${parts[0]#*=}")"
$py "$here/merge.py" "$schema" det.tflite "${parts[@]}"
$py "$here/verify.py" "$DET.onnx" det.tflite

parts=()
for w in $REC_WIDTHS; do
  parts+=("w$w=$(convert "$REC.onnx" "rec_w$w" "1,3,48,$w")")
done
$py "$here/merge.py" "$schema" rec.tflite "${parts[@]}"
$py "$here/verify.py" "$REC.onnx" rec.tflite

# the recognizer's characters live in the ONNX metadata; stored as a JSON array in plain ASCII
$py -c "
import json, onnx, sys
m = onnx.load(sys.argv[1])
keys = dict((p.key, p.value) for p in m.metadata_props)['character'].splitlines()
json.dump(keys, open('keys.json', 'w'), ensure_ascii=True)
" "$REC.onnx"

mkdir -p "$assets"
cp det.tflite rec.tflite keys.json "$assets/"
ls -l "$assets"
