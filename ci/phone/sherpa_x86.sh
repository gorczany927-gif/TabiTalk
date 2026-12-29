#!/bin/bash
# Test build only: sherpa-onnx's x86_64 libraries, renamed the same way as the arm64 ones (see NOTES.md "ONNX Runtime clash").
set -e
D=app/src/main/jniLibs/x86_64; mkdir -p "$D"
curl -sSfL --retry 4 -o /tmp/sherpa.aar https://github.com/k2-fsa/sherpa-onnx/releases/download/v1.13.8/sherpa-onnx-1.13.8.aar
echo "633c24321e06b1fe79feafa03ea16cbc0f8a286641e2da3559bac91bdb13bd96  /tmp/sherpa.aar" | sha256sum -c -
unzip -qoj /tmp/sherpa.aar 'jni/x86_64/libsherpa-onnx-jni.so' 'jni/x86_64/libonnxruntime.so' -d "$D"
python3 - "$D" <<'P'
import sys, os
d = sys.argv[1]
for f, g in (("libsherpa-onnx-jni.so", "libsherpa-onnx-jni.so"), ("libonnxruntime.so", "libsherpa_ort1.so")):
    b = open(f"{d}/{f}", "rb").read(); n = b.count(b"libonnxruntime.so\0"); assert n >= 1, f
    os.remove(f"{d}/{f}"); open(f"{d}/{g}", "wb").write(b.replace(b"libonnxruntime.so\0", b"libsherpa_ort1.so\0")); print(g, n)
P
