#!/usr/bin/env bash
# Usuwa stare wydania, a zostawia ZOSTAW najnowszych. Bez USUN=true tylko wypisuje, co by usunął.
# Nie rusza tagów, wydania oznaczonego jako najnowsze, szkiców ani wydań o innej nazwie niż vX.Y.Z-bN.
set -euo pipefail

ZOSTAW=${ZOSTAW:-5}
if ! [[ $ZOSTAW =~ ^[0-9]{1,3}$ ]] || ((10#$ZOSTAW < 3)); then
  echo "Zostawić trzeba co najmniej 3 wydania, a podano: $ZOSTAW"; exit 1
fi
ZOSTAW=$((10#$ZOSTAW))
RAPORT=${GITHUB_STEP_SUMMARY:-/dev/null}
pisz() { echo "$1" | tee -a "$RAPORT"; }

najnowsze=$(gh api "repos/$GH_REPO/releases/latest" --jq .tag_name)
wszystkie=""
for ((strona = 1; ; strona++)); do
  czesc=$(gh api "repos/$GH_REPO/releases?per_page=100&page=$strona" --jq '.[] | select(.draft | not) | "\(.id) \(.tag_name)"')
  [ -n "$czesc" ] || break
  wszystkie+="$czesc"$'\n'
done
# Kolejność według numeru builda, bo daty wydań bywają takie same.
stare=$(awk '$2 ~ /^v[0-9.]+-b[0-9]+$/ { n = $2; sub(/.*-b/, "", n); print n, $1, $2 }' <<< "$wszystkie" |
  sort -rn | tail -n "+$((ZOSTAW + 1))" | awk -v n="$najnowsze" '$3 != n { print $2, $3 }')
if [ -z "$stare" ]; then pisz "Nie ma czego sprzątać."; exit 0; fi

# Opis zmian znika razem z wydaniem, więc najpierw musi być w CHANGELOG.md.
brak=""
while read -r _ tag; do
  wersja=${tag#v}; wersja=${wersja%-b*}
  grep -qF "## $wersja (${tag##*-b})" CHANGELOG.md || brak+=" $tag"
done <<< "$stare"
if [ -n "$brak" ]; then pisz "Nic nie usunięto. W CHANGELOG.md brakuje:$brak"; exit 1; fi

ile=$(wc -l <<< "$stare")
if [ "${USUN:-false}" != true ]; then
  pisz "Do usunięcia: $ile. Na razie nic nie zniknęło. Uruchom ponownie z zaznaczonym „Usuń naprawdę”."
  while read -r _ tag; do pisz "- $tag"; done <<< "$stare"
  exit 0
fi
while read -r id tag; do
  gh api -X DELETE "repos/$GH_REPO/releases/$id" > /dev/null
  pisz "- usunięto $tag"
done <<< "$stare"
pisz "Usunięto wydań: $ile. Tagi zostały."
