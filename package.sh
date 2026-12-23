#!/bin/sh
# Construit les applications macOS UstoPay (client, banquier, serveur) avec jpackage
# et les installe dans ~/Applications.
#
#   ./package.sh            construit puis installe
#   ./package.sh --no-install   construit seulement (résultat dans dist/apps)
#
# Nécessite un JDK 17 ou plus récent (jlink, jpackage) et macOS (sips, iconutil).
set -e
cd "$(dirname "$0")"

INSTALL=1
[ "$1" = "--no-install" ] && INSTALL=0

VERSION=1.0
DEST="$HOME/Applications"
WORK=build/package
APPS=dist/apps
ICON_SRC=docs/logo/ustopay_app_icon.png

# Applications : nom affiché | classe principale | identifiant | options Java
APP_LIST='UstoPay|com.ebanking.client.ClientApp|dz.usto.ustopay.client|
UstoPay Banquier|com.ebanking.banker.BankerApp|dz.usto.ustopay.banker|
UstoPay Serveur|com.ebanking.server.BankServer|dz.usto.ustopay.server|-Dustopay.installed=true'

for tool in jar jdeps jlink jpackage sips iconutil; do
    command -v "$tool" >/dev/null || { echo "Outil introuvable : $tool"; exit 1; }
done

# Les applications ouvertes doivent être fermées avant d'être remplacées.
if [ $INSTALL = 1 ] && pgrep -f "$DEST/UstoPay" >/dev/null; then
    echo "Fermez d'abord les applications UstoPay ouvertes (client, banquier, serveur)."
    exit 1
fi

echo "1/5 Compilation"
./build.sh

echo "2/5 Archive JAR"
rm -rf "$WORK" "$APPS"
mkdir -p "$WORK/input" "$WORK/UstoPay.iconset" "$APPS"
jar --create --file "$WORK/input/ustopay.jar" -C out .

echo "3/5 Icône"
# Le logo remplit toute l'image : on le réduit à 824 px dans un carré de 1024 px (grille macOS).
cat > "$WORK/Pad.java" <<'EOF'
import java.awt.*; import java.awt.image.BufferedImage; import java.io.File; import javax.imageio.ImageIO;
public class Pad {
    public static void main(String[] a) throws Exception {
        BufferedImage src = ImageIO.read(new File(a[0]));
        BufferedImage out = new BufferedImage(1024, 1024, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.drawImage(src, 100, 100, 824, 824, null);
        g.dispose();
        ImageIO.write(out, "png", new File(a[1]));
    }
}
EOF
java "$WORK/Pad.java" "$ICON_SRC" "$WORK/icon1024.png"
for s in 16 32 128 256 512; do
    sips -z $s $s "$WORK/icon1024.png" --out "$WORK/UstoPay.iconset/icon_${s}x${s}.png" >/dev/null
    d=$((s * 2))
    sips -z $d $d "$WORK/icon1024.png" --out "$WORK/UstoPay.iconset/icon_${s}x${s}@2x.png" >/dev/null
done
iconutil -c icns "$WORK/UstoPay.iconset" -o "$WORK/UstoPay.icns"

echo "4/5 Environnement Java embarqué"
MODULES=$(jdeps --multi-release base --print-module-deps --ignore-missing-deps "$WORK/input/ustopay.jar")
jlink --add-modules "$MODULES,java.logging,jdk.localedata" --strip-debug --no-header-files --no-man-pages \
      --output "$WORK/runtime"

echo "5/5 Applications"
echo "$APP_LIST" | while IFS='|' read -r name main id opts; do
    echo "   - $name"
    if [ -n "$opts" ]; then
        jpackage --type app-image --dest "$APPS" --name "$name" --input "$WORK/input" \
            --main-jar ustopay.jar --main-class "$main" --runtime-image "$WORK/runtime" \
            --icon "$WORK/UstoPay.icns" --mac-package-identifier "$id" \
            --app-version $VERSION --vendor "USTO-MB" --java-options "$opts"
    else
        jpackage --type app-image --dest "$APPS" --name "$name" --input "$WORK/input" \
            --main-jar ustopay.jar --main-class "$main" --runtime-image "$WORK/runtime" \
            --icon "$WORK/UstoPay.icns" --mac-package-identifier "$id" \
            --app-version $VERSION --vendor "USTO-MB"
    fi
done

if [ $INSTALL = 1 ]; then
    mkdir -p "$DEST"
    echo "$APP_LIST" | while IFS='|' read -r name rest; do
        rm -rf "$DEST/$name.app"
        cp -R "$APPS/$name.app" "$DEST/"
    done
    # Première installation : le serveur reprend les données du projet.
    DATA="$HOME/Library/Application Support/UstoPay"
    mkdir -p "$DATA"
    if [ ! -f "$DATA/bank.dat" ] && [ -f data/bank.dat ]; then
        cp data/bank.dat "$DATA/bank.dat"
        # un bank.dat chiffré ne se lit qu'avec sa clé AES : elle voyage avec lui
        [ -f data/bank.key ] && cp data/bank.key "$DATA/bank.key" && chmod 600 "$DATA/bank.key"
        echo "Données copiées vers $DATA/bank.dat"
    fi
    # Clé privée TLS du serveur (RMI sur SSL) : jamais dans les applications, seulement dans ses données.
    cp data/server.p12 "$DATA/server.p12" && chmod 600 "$DATA/server.p12"
    # Clé de l'assistant IA (Groq, gratuite) : seulement sur le serveur, jamais dans les applications.
    if [ -f data/ai.key ] && [ ! -f "$DATA/ai.key" ]; then cp data/ai.key "$DATA/ai.key" && chmod 600 "$DATA/ai.key"; fi
    echo "Installé dans $DEST : UstoPay, UstoPay Banquier, UstoPay Serveur"
else
    echo "Applications prêtes dans $APPS"
fi
