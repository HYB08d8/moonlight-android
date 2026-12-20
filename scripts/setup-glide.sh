#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p app/glide-deps app/src/main/assets/glide/honorable_sturgeon
fetch(){ curl --fail --location --retry 3 --silent --show-error "$1" -o "$2.tmp"; mv "$2.tmp" "$2"; }
aar=https://gitlab.futo.org/keyboard/android-libs/-/raw/be4362cf82022e613cd34ff95d579c8502eaad8e/futo-swipe-release.aar
fetch "$aar" app/glide-deps/futo-swipe-release.aar
unzip -tq app/glide-deps/futo-swipe-release.aar
model=https://huggingface.co/futo-org/futo-swipe/resolve/4d59ad94b159807a024a7ea6fae2c2674f10e325/honorable_sturgeon
for f in model_fp32.pte metadata.json; do fetch "$model/$f" "app/src/main/assets/glide/honorable_sturgeon/$f"; done
fetch https://huggingface.co/futo-org/futo-swipe/resolve/a504628/LICENSE.md app/src/main/assets/glide/FUTO-MODEL-LICENSE.md
words=https://raw.githubusercontent.com/first20hours/google-10000-english/d0736d492489198e4f9d650c7ab4143bc14c1e9e
fetch "$words/google-10000-english.txt" app/src/main/assets/glide/english.txt
fetch "$words/LICENSE.md" app/src/main/assets/glide/ENGLISH-LICENSE.md
