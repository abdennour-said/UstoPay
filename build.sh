#!/bin/sh
# Compile le projet dans out/ (Java 11 ou plus récent)
cd "$(dirname "$0")"
# Premier lancement : chaque machine crée ses propres certificats TLS (ils ne sont pas dans le dépôt)
T=src/com/ebanking/common/tls
if [ ! -f data/server.p12 ] || [ ! -f "$T/server.cer" ] || [ ! -f "$T/callback.p12" ]; then
    sh tls/generer-certificats.sh || exit 1
fi
rm -rf out && mkdir out
javac --release 11 -encoding UTF-8 -d out $(find src -name '*.java') || exit 1
(cd src && find . \( -name '*.png' -o -name '*.tsv' -o -name '*.html' -o -name '*.css' -o -name '*.js' -o -name '*.webmanifest' -o -name '*.ttf' -o -name '*.p12' -o -name '*.cer' \) -exec sh -c 'mkdir -p "../out/$(dirname "$1")" && cp "$1" "../out/$1"' _ {} \;)
echo "Compilation terminée → out/"
