#!/bin/sh
# Lance le serveur RMI. Options : --port 1099 --banker-password admin --data data/bank.dat --nogui
cd "$(dirname "$0")"
[ -d out ] || ./build.sh
java -cp out com.ebanking.server.BankServer "$@"
