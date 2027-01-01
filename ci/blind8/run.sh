#!/usr/bin/env bash
# The app's own translation on a computer. usage: run.sh new|old work-dir out-dir set.tsv...
# Fetches the libraries the app uses (same versions) and the files the phone downloads; the graph is the one packed into the app.
set -euo pipefail
export LC_ALL=C.UTF-8
M=$1 W=$2 O=$3; shift 3
R=$(cd "$(dirname "$0")/../.." && pwd); mkdir -p "$W/jar" "$W/$M" "$W/cls" "$O"
jar() { [ -f "$W/jar/$2" ] || curl -sSfL --retry 5 --retry-all-errors -o "$W/jar/$2" "https://repo1.maven.org/maven2/$1/$2"; echo "$3  $W/jar/$2" | sha256sum -c --quiet -; }
jar com/microsoft/onnxruntime/onnxruntime/1.32.0 onnxruntime-1.32.0.jar 5f14563a52ac9dd5166c18b18ce837fd7589d4834e76e4e552c7b053d4b0538c
jar ai/djl/huggingface/tokenizers/0.33.0 tokenizers-0.33.0.jar 4ac75d5d82e277bd7a0a0b6f34b4a6c8b659b64fd900995d1128f2272c9de25b
jar ai/djl/api/0.33.0 api-0.33.0.jar f69536645360f6475c8696a1a25289b76fa2794fcd5556d274a055b2b561930f
jar com/google/code/gson/gson/2.10.1 gson-2.10.1.jar 4241c14a7727c34feea6507ec801318a3d4a90f070e4525681079fb94ee4c593
jar net/java/dev/jna/jna/5.14.0 jna-5.14.0.jar 34ed1e1f27fa896bca50dbc4e99cf3732967cec387a7a0d5e3486c09673fe8c6
jar org/slf4j/slf4j-api/1.7.36 slf4j-api-1.7.36.jar d3ef575e3e4979678dc01bf1dcce51021493b4d11fb7f1be8ad982877c16a1c0
cd "$W/$M"
if [ "$M" = new ]; then
  B="https://github.com/${GITHUB_REPOSITORY}/releases/download/models-v1"
  for p in a b c d; do [ -f hymt3-$p.bin ] || curl -sSfL --retry 4 -o hymt3-$p.bin "$B/hymt3-$p.bin" & done; wait
  [ -f tokenizer.json ] || curl -sSfL --retry 4 -o tokenizer.json "$B/hymt3-tokenizer.json"
  sha256sum -c --quiet - <<'X'
37c77877aa482231c517d41fed0140bd899168401ca741783707ab7db8328f29  hymt3-a.bin
8f470efe1edba288a57d06fcc5213e808ced6aa91900a299ff3426f43df770f7  hymt3-b.bin
8f6cae71ec379eb96048fdfc8922342641fa95e8cdd9fd362f91f70edb9b150a  hymt3-c.bin
0c321cb5106f331f9c968cde672bd757680ba11792849c00983e3d7e9fba940c  hymt3-d.bin
b475bbef1b0b2fd57dcb865332b546475bd1ede2deb3bb91bafd0c047a8a530a  tokenizer.json
X
  cp "$R/app/src/main/assets/hy/hymt3.onnx" graph.onnx
else
  if [ ! -f model_int8_final.onnx.data ]; then
    curl -sSfL --retry 4 -o ../hymt.zip https://github.com/niedev/OnnxModelsEnhancer/releases/download/v1.0.0-beta/HY-MT.zip
    unzip -q -j -o ../hymt.zip -d .; rm ../hymt.zip
  fi
  echo "0278e3c752f1379ed6a628c8b6c7e2e15a7f348e82b0c51da0ca3a2e21b7b9f1  model_int8_final.onnx.data" | sha256sum -c --quiet -
  cp "$R/app/src/main/assets/hy/hymt15.onnx" graph.onnx
fi
cd "$R"
CP=$(ls "$W"/jar/*.jar | tr '\n' ':')
javac -encoding UTF-8 -nowarn -d "$W/cls" -cp "$CP" -sourcepath app/src/main/java:ci/blind8/stub ci/blind8/AppEval.java
java -Xmx2g ${JOPT:-} -Dstdout.encoding=UTF-8 -cp "$CP$W/cls" nie.translator.rtranslator.tabitalk.AppEval app/src/main/assets "$W/$M/graph.onnx" "$W/$M/tokenizer.json" "$O" "$M" "$@" 2>&1 | grep -v "SLF4J\|CleanUnused"
