#!/usr/bin/env bash
# Vérifie que le tag TAG peut devenir une release, et écrit la version de l'app.
# À lancer à la racine du dépôt, sur le commit du tag, avec tout l'historique.
set -euo pipefail

: "${TAG:?TAG manque}"
version=$(sed -nE 's/^ *versionName = "([0-9]+\.[0-9]+\.[0-9]+)"$/\1/p' app/build.gradle.kts)
[[ "$version" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || { echo "versionName illisible dans app/build.gradle.kts" >&2; exit 1; }

# v1, v1.0 et v1.0.0 désignent tous la version 1.0.0.
[[ "$TAG" =~ ^v([0-9]+)(\.([0-9]+))?(\.([0-9]+))?$ ]] || { echo "Le tag n'est pas une version (v1, v1.0 ou v1.0.0)" >&2; exit 1; }
wanted="${BASH_REMATCH[1]}.${BASH_REMATCH[3]:-0}.${BASH_REMATCH[5]:-0}"
if [[ "$wanted" != "$version" ]]; then
    echo "Le tag demande la version $wanted, mais l'app est en $version" >&2
    exit 1
fi

git merge-base --is-ancestor HEAD origin/main || { echo "Le commit du tag n'est pas dans main" >&2; exit 1; }
echo "$version"
