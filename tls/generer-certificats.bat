@echo off
rem Genere les certificats TLS de UstoPay (RMI sur SSL)
cd /d "%~dp0.."
set TLS=src\com\ebanking\common\tls
if not exist data mkdir data
if not exist %TLS% mkdir %TLS%
del /q data\server.p12 %TLS%\server.cer %TLS%\callback.p12 2>nul
keytool -genkeypair -alias server -keyalg EC -groupname secp256r1 -sigalg SHA256withECDSA -validity 3650 -dname "CN=UstoPay Server, O=USTOMB, C=DZ" -ext "SAN=dns:localhost,ip:127.0.0.1" -storetype PKCS12 -keystore data\server.p12 -storepass ustopay -keypass ustopay
keytool -exportcert -rfc -alias server -keystore data\server.p12 -storepass ustopay -file %TLS%\server.cer
keytool -genkeypair -alias callback -keyalg EC -groupname secp256r1 -sigalg SHA256withECDSA -validity 3650 -dname "CN=UstoPay Client Callback, O=USTOMB, C=DZ" -storetype PKCS12 -keystore %TLS%\callback.p12 -storepass ustopay -keypass ustopay
