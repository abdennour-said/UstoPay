#!/bin/sh
# Génère les certificats TLS de UstoPay (RMI sur SSL). À relancer seulement pour changer les clés.
#  - data/server.p12               : clé privée + certificat du SERVEUR (secret, reste sur le serveur)
#  - src/.../tls/server.cer        : certificat public du serveur, embarqué dans les clients (confiance)
#  - src/.../tls/callback.p12      : clé des rappels client → serveur (chiffre le canal des notifications)
cd "$(dirname "$0")/.."
PASS=ustopay
TLS=src/com/ebanking/common/tls
mkdir -p data "$TLS"
rm -f data/server.p12 "$TLS/server.cer" "$TLS/callback.p12"
keytool -genkeypair -alias server -keyalg EC -groupname secp256r1 -sigalg SHA256withECDSA -validity 3650 \
    -dname "CN=UstoPay Server, O=USTOMB, C=DZ" -ext "SAN=dns:localhost,ip:127.0.0.1" \
    -storetype PKCS12 -keystore data/server.p12 -storepass $PASS -keypass $PASS
keytool -exportcert -rfc -alias server -keystore data/server.p12 -storepass $PASS -file "$TLS/server.cer"
keytool -genkeypair -alias callback -keyalg EC -groupname secp256r1 -sigalg SHA256withECDSA -validity 3650 \
    -dname "CN=UstoPay Client Callback, O=USTOMB, C=DZ" \
    -storetype PKCS12 -keystore "$TLS/callback.p12" -storepass $PASS -keypass $PASS
chmod 600 data/server.p12
echo "Certificats générés."
