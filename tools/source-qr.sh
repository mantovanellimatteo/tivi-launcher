#!/bin/bash
# Redraws the QR code in Settings → About from the source link in res/raw/about.txt.
set -euo pipefail
cd "$(dirname "$0")/.."
command -v qrencode >/dev/null || { echo "Install qrencode first (brew install qrencode / apt install qrencode)." >&2; exit 1; }
qrencode -t PNG -s 12 -m 2 -l M -o res/drawable-nodpi/qr_source.png "$(sed -n 's/^source=//p' res/raw/about.txt)"
