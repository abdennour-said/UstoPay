#!/bin/sh
# Lance l'espace banquier. Options : --host <ip du serveur> --port 1099
cd "$(dirname "$0")"
[ -d out ] || ./build.sh
java -cp out com.ebanking.banker.BankerApp "$@"
