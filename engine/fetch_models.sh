#!/usr/bin/env bash
set -euo pipefail
dest="${1:?model asset directory required}"
mkdir -p "$dest"
fetch_model() {
    local url="$1" name="$2" sha="$3"
    curl --fail --show-error --silent --location --retry 3 --proto '=https' --connect-timeout 30 --max-time 360 "$url" -o "$dest/$name.part"
    printf '%s  %s\n' "$sha" "$dest/$name.part" | sha256sum -c -
    mv "$dest/$name.part" "$dest/$name"
}
fetch_model 'https://huggingface.co/Chris-Kode/beat-this-final0-onnx/resolve/main/beat-this-final0.onnx' beat-final0.onnx af7b99f72844d464ac87a379ce4fa98e81b8f46735a743ce23b5972a21c78be3
fetch_model 'https://huggingface.co/MixDirective/open-unmix-umxhq-vocals-onnx/resolve/main/model.onnx' umxhq-vocals.onnx f27742bb52b24cb039614dc76d0764e279df3eb2a9d6daa82c6daee3369ec747
curl --fail --silent --show-error --location --retry 3 --proto '=https' --max-time 60 'https://huggingface.co/Chris-Kode/beat-this-final0-onnx/resolve/main/LICENSE' -o "$dest/beat-this-LICENSE.txt"
curl --fail --silent --show-error --location --retry 3 --proto '=https' --max-time 60 'https://huggingface.co/MixDirective/open-unmix-umxhq-vocals-onnx/resolve/main/LICENSE' -o "$dest/open-unmix-LICENSE.txt"
grep -qi 'permission is hereby granted' "$dest/beat-this-LICENSE.txt"
grep -qi 'permission is hereby granted' "$dest/open-unmix-LICENSE.txt"
cat > "$dest/NOTICE.txt" <<'EOF'
Beat This! final0: Foscarin, Schlueter, Widmer, JKU Linz, ISMIR 2024.
ONNX conversion: https://huggingface.co/Chris-Kode/beat-this-final0-onnx
Upstream: https://github.com/CPJKU/beat_this
The converter reports that its checkpoint was obtained from a mirror, not
directly compared to the JKU checkpoint. See the model card for details.
Open-Unmix UMX-HQ vocals: Stoeter et al., Inria, 2019.
ONNX conversion: https://huggingface.co/MixDirective/open-unmix-umxhq-vocals-onnx
Upstream: https://github.com/sigsep/open-unmix-pytorch
Both model distributions identify their weights as MIT licensed.
The accompanying model-specific license texts apply. No assets were
copied from Laya. Outputs are estimates, not guaranteed ground truth.
EOF
