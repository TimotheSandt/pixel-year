#!/usr/bin/env bash
# Vérifie l'APK avant de le publier : certificat attendu, version, non débogable, aucune permission de réseau de plus qu'INTERNET.
# check-apk.sh <apk> <version>
set -euo pipefail

apk=$1
version=$2
# Certificat des APK déjà installés. Public : il ne permet pas de signer. Un autre empêcherait la mise à jour.
expected=1cd5dbe36ba67d2a06f1b9072100a322853cc980d386755a26946b455d45f5d5

tools=$(find "${ANDROID_HOME:?ANDROID_HOME manque}/build-tools" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -n 1)
certificates=$("$tools/apksigner" verify --print-certs "$apk" | sed -nE 's/^.*certificate SHA-256 digest: ([0-9a-f]+)$/\1/p' | sort -u)
[[ "$certificates" == "$expected" ]] || { echo "Certificat inattendu : ${certificates:-aucun}" >&2; exit 1; }

badging=$("$tools/aapt2" dump badging "$apk")
grep -qF "versionName='$version'" <<< "$badging" || { echo "L'APK n'est pas en version $version" >&2; exit 1; }
if grep -q "^application-debuggable" <<< "$badging"; then echo "L'APK est débogable" >&2; exit 1; fi
# INTERNET sert au rapport écrit en ligne, à la carte en ligne et aux fichiers demandés (NetworkRulesTest). Le reste viendrait d'une bibliothèque.
if grep -qE "'android.permission.(ACCESS_NETWORK_STATE|ACCESS_WIFI_STATE|CHANGE_NETWORK_STATE|CHANGE_WIFI_STATE|ACCESS_LOCAL_NETWORK|ACCESS_BACKGROUND_LOCATION)'" <<< "$badging"; then echo "L'APK demande une permission de trop" >&2; exit 1; fi
# Exige le refus écrit, au lieu de chercher l'autorisation : si l'outil change de présentation, le contrôle échoue au lieu de se taire.
manifest=$("$tools/aapt2" dump xmltree --file AndroidManifest.xml "$apk")
grep -qE "android:networkSecurityConfig\(0x[0-9a-f]+\)=@" <<< "$manifest" || { echo "L'APK n'a pas de règles de réseau" >&2; exit 1; }
if grep -q "android:usesCleartextTraffic" <<< "$manifest"; then echo "L'APK décide du trafic en clair hors de ses règles de réseau" >&2; exit 1; fi
network=$("$tools/aapt2" dump xmltree --file res/xml/network_security_config.xml "$apk")
[[ "$(grep -c "cleartextTrafficPermitted" <<< "$network")" == 1 ]] && grep -qE "cleartextTrafficPermitted=(\"false\"|false)( |$)" <<< "$network" ||
  { echo "L'APK accepte le trafic en clair" >&2; exit 1; }
grep -qF "'arm64-v8a'" <<< "$badging" || { echo "L'APK ne s'installerait pas sur un téléphone 64 bits" >&2; exit 1; }
grep -qF "'armeabi-v7a'" <<< "$badging" || { echo "L'APK ne s'installerait plus sur un téléphone 32 bits" >&2; exit 1; }
if grep -qF "'x86_64'" <<< "$badging"; then echo "L'APK contient le code de l'émulateur" >&2; exit 1; fi
# Lu d'abord en entier : sous pipefail, un grep qui s'arrête tôt ferait échouer unzip, et le contrôle passerait à tort.
files=$(unzip -l "$apk")
if grep -qF "lib/armeabi-v7a/libmaplibre.so" <<< "$files"; then echo "L'APK contient le code 32 bits de la carte" >&2; exit 1; fi
echo "APK vérifié : $version, certificat attendu"
