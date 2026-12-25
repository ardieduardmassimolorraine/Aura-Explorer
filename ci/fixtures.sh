#!/usr/bin/env bash
# Builds the test files with the official tools, so the app is checked against archives it did not make.
set -euo pipefail
OUT="$PWD/app/src/androidTest/assets/fixtures"
WORK="$(mktemp -d)"
rm -rf "$OUT"; mkdir -p "$OUT" "$WORK/tree/sub" "$WORK/tree/empty"

printf 'Hello from Aura\n' > "$WORK/tree/hello.txt"
printf 'Texto con acentos: canción, niño\n' > "$WORK/tree/sub/ñandú canción.txt"
head -c 2500000 /dev/urandom > "$WORK/tree/sub/big.bin"
( cd "$WORK/tree" && find . -type f -print0 | sort -z | xargs -0 sha256sum | sed 's|  \./|  |' ) > "$OUT/manifest.sha256"

cd "$WORK/tree"
rar a -r -idq "$OUT/plain.rar" .
rar a -r -idq -psecret "$OUT/pass.rar" .
rar a -r -idq -hpsecret "$OUT/headers.rar" .
rar a -r -idq -s "$OUT/solid.rar" .
rar a -r -idq -v1m "$OUT/split.rar" .
7z a -bso0 -bsp0 "$OUT/plain.7z" .
7z a -bso0 -bsp0 -psecret -mhe=on "$OUT/enc.7z" .
7z a -bso0 -bsp0 -tzip -mcu=on "$OUT/tree.zip" .
7z a -bso0 -bsp0 -tzip -mcu=on -psecret -mem=ZipCrypto "$OUT/legacy.zip" .
7z a -bso0 -bsp0 -tzip -mcu=on -psecret -mem=AES256 "$OUT/aes.zip" .
tar -cf "$OUT/tree.tar" .
tar -czf "$OUT/targz.bin" .   # Android's packager would unpack a file ending in .gz
tar -cjf "$OUT/tree.tar.bz2" .
tar -cJf "$OUT/tree.tar.xz" .

# The older RAR4 format can only be written by older versions of rar.
if curl -fsSL https://www.rarlab.com/rar/rarlinux-x64-612.tar.gz -o "$WORK/rar612.tar.gz"; then
  mkdir "$WORK/rar612" && tar -xzf "$WORK/rar612.tar.gz" -C "$WORK/rar612"
  "$WORK/rar612/rar/rar" a -r -idq -ma4 "$OUT/rar4.rar" .
  "$WORK/rar612/rar/rar" a -r -idq -ma4 -psecret "$OUT/rar4pass.rar" .
else
  echo "WARNING: old rar not available, RAR4 is not tested"
fi

# Damaged files
size=$(stat -c %s "$OUT/plain.rar")
head -c $((size * 6 / 10)) "$OUT/plain.rar" > "$OUT/broken.rar"
python3 - "$OUT" <<'PY'
import sys, zipfile
out = sys.argv[1]
data = bytearray(open(out + '/tree.zip', 'rb').read())
for i in range(len(data) // 3, len(data) // 3 + 4000):
    data[i] ^= 0x5A
open(out + '/broken.zip', 'wb').write(data)
with zipfile.ZipFile(out + '/slip.zip', 'w') as z:
    z.writestr('ok.txt', 'fine')
    z.writestr('../evil.txt', 'should never appear outside')
PY

# Media used by the screen tests
ffmpeg -loglevel error -y -f lavfi -i "gradients=s=1280x960:c0=0xff1744:c1=0x120309" -frames:v 1 "$OUT/photo.jpg"
ffmpeg -loglevel error -y -f lavfi -i "gradients=s=960x1280:c0=0x3d7bff:c1=0x05020a" -frames:v 1 "$OUT/photo2.jpg"
ffmpeg -loglevel error -y -f lavfi -i testsrc=size=640x360:rate=24 -f lavfi -i sine=frequency=330 -t 20 \
  -c:v libx264 -pix_fmt yuv420p -c:a aac -shortest "$OUT/clip.mp4"
ffmpeg -loglevel error -y -f lavfi -i sine=frequency=440 -t 30 -metadata title="Aura Test Song" -metadata artist="Atlas Company" "$OUT/song.mp3"
python3 - "$OUT/doc.pdf" <<'PY'
import sys
objs = [b'<</Type/Catalog/Pages 2 0 R>>', b'<</Type/Pages/Kids[3 0 R]/Count 1>>',
        b'<</Type/Page/Parent 2 0 R/MediaBox[0 0 420 595]/Resources<</Font<</F1 4 0 R>>>>/Contents 5 0 R>>',
        b'<</Type/Font/Subtype/Type1/BaseFont/Helvetica>>']
text = b'BT /F1 28 Tf 60 500 Td (Aura Explorer PDF test) Tj ET'
objs.append(b'<</Length %d>>\nstream\n%s\nendstream' % (len(text), text))
pdf, offs = bytearray(b'%PDF-1.4\n'), []
for i, o in enumerate(objs, 1):
    offs.append(len(pdf))
    pdf += b'%d 0 obj\n%s\nendobj\n' % (i, o)
x = len(pdf)
pdf += b'xref\n0 %d\n0000000000 65535 f \n' % (len(objs) + 1)
pdf += b''.join(b'%010d 00000 n \n' % o for o in offs)
pdf += b'trailer\n<</Size %d/Root 1 0 R>>\nstartxref\n%d\n%%%%EOF\n' % (len(objs) + 1, x)
open(sys.argv[1], 'wb').write(pdf)
PY
ls -l "$OUT"
