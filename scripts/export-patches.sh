#!/bin/sh
# Наши изменения поверх OsmAnd — набором патчей в папку (бэкап в репозиторий rumb-osmand-patch).
# Использование: scripts/export-patches.sh <папка>
# В папке: patches/*.patch (git format-patch от коммита OsmAnd, на котором стоит форк), BASE, README.md.
set -e
out=${1:?папка}
cd "$(dirname "$0")/.."
base=$(git log --format=%H --author='^(?!eugene-vereshchagin).*' --perl-regexp -1 rumb)
mkdir -p "$out/patches"
rm -f "$out"/patches/*.patch
git format-patch -q --no-signature -o "$out/patches" "$base..rumb"
echo "$base" > "$out/BASE"
cat > "$out/README.md" <<EOF
# rumb-osmand-patch

Android-часть Rumb: изменения поверх OsmAnd (https://github.com/osmandapp/OsmAnd), набором патчей.
Свой код — во флейворе \`rumb\` (\`OsmAnd/src-rumb\`, \`OsmAnd/res-rumb\`); правки исходников OsmAnd
помечены \`// rumb:\`. План — \`RUMB-PLAN.md\` (в патчах).

Собрать форк:

    git clone https://github.com/osmandapp/OsmAnd && cd OsmAnd
    git checkout -b rumb \$(cat ../rumb-osmand-patch/BASE)
    git am ../rumb-osmand-patch/patches/*.patch

Общее ядро формата и синхронизации — \`rumb-core\` (ветка \`rumb-core\` репозитория rumb), рядом с
форком в папке \`rumb-core\`.

Коммит OsmAnd: \`$base\`. Патчей: $(ls "$out/patches" | wc -l). Выгружено $(date -I).
EOF
