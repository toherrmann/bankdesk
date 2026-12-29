#!/usr/bin/env bash
# Ende-zu-Ende-Test der Paketquellen (Feature 42): Debian 13, Fedora, Rocky 9 und 10 sowie openSUSE Leap 16 und
# Tumbleweed installieren BankDesk aus der Quelle.
#
#   test-repos.sh BUCKET URL
#
# URL ist die Adresse, mit der die Quelle gebaut wurde (vars.REPO_URL); in bankdesk.sources und bankdesk.repo wird sie
# für den Test durch den lokalen Server ersetzt.
# Startet einen HTTP-Server auf BUCKET (wie R2, nur lokal) und prüft je in einem Container:
#   Debian 13:   Schlüssel und bankdesk.sources wie in der README, apt-get install bankdesk; der AppStream-Katalog
#                (DEP-11) der Quelle muss die App mit Paket und Lizenz MIT liefern (Bug 13: GNOME Software).
#   Fedora, Rocky: bankdesk.repo, dnf install bankdesk mit gpgcheck und repo_gpgcheck.
#   openSUSE:     dieselbe bankdesk.repo für zypper; Schlüssel beim refresh übernommen, wie nach der Rückfrage.
# Überall danach: ldd findet für jede native Bibliothek von JavaFX alle Systembibliotheken (Bug 15: unter openSUSE
# fehlte libgthread-2.0.so.0, JavaFX startete nicht). Die Bibliotheken stecken in den Jars des Pakets und werden hier
# vorab ausgepackt (im Container fehlt unzip), ohne die ffmpeg-Plugins (je ffmpeg-Version eins, optional).
set -euo pipefail

bucket=$(realpath "$1")
public=${2%/}
port=8765
url="http://127.0.0.1:$port"
python3 -m http.server "$port" --bind 127.0.0.1 --directory "$bucket" > /dev/null 2>&1 &
server=$!
trap 'kill $server' EXIT
sleep 1

fxlibs=$(mktemp -d)
deb=$(find "$bucket/apt/pool" -name 'bankdesk_*.deb' | sort -V | tail -n 1)
dpkg-deb --fsys-tarfile "$deb" | tar -x -C "$fxlibs" ./opt/bankdesk/lib/app/javafx
for jar in "$fxlibs"/opt/bankdesk/lib/app/javafx/*.jar; do
  unzip -q -j -o "$jar" '*.so' -x '*libavplugin*' -d "$fxlibs/so" 2> /dev/null || true
done
test -f "$fxlibs/so/libglassgtk3.so"
check_libs='
  missing=$(for f in /fxlibs/*.so; do
    LD_LIBRARY_PATH=/fxlibs:/opt/bankdesk/lib/runtime/lib/server ldd "$f" | grep "not found" || true
  done | sort -u)
  if [ -n "$missing" ]; then echo "JavaFX findet Systembibliotheken nicht:" >&2; echo "$missing" >&2; exit 1; fi
  echo "JavaFX: alle Systembibliotheken vorhanden ($(ls /fxlibs | wc -l) Bibliotheken geprüft)"
'

run() {
  local image=$1 script=$2
  echo "::group::$image"
  docker run --rm --network host -v "$fxlibs/so:/fxlibs:ro" -e URL="$url" -e PUBLIC="$public" "$image" \
    bash -euo pipefail -c "$script$check_libs"
  echo "::endgroup::"
}

# appstream vor dem Eintragen der Quelle installieren: erst dann lädt apt die DEP-11-Daten mit (50appstream)
run debian:13 '
  export DEBIAN_FRONTEND=noninteractive
  apt-get update -q
  apt-get install -y -q --no-install-recommends curl ca-certificates appstream > /dev/null
  install -d -m 755 /etc/apt/keyrings
  curl -fsSL "$URL/bankdesk.asc" -o /etc/apt/keyrings/bankdesk.asc
  curl -fsSL "$URL/apt/bankdesk.sources" | sed "s|$PUBLIC|$URL|" > /etc/apt/sources.list.d/bankdesk.sources
  apt-get update -q
  apt-get install -y -q bankdesk > /dev/null
  dpkg-query -W bankdesk
  test -x /opt/bankdesk/bin/BankDesk
  # Menüeintrag als Datei des Pakets (Bug 14): ohne ihn findet GNOME Software BankDesk nicht
  test -f /usr/share/applications/bankdesk-BankDesk.desktop
  appstreamcli refresh-cache --force > /dev/null
  appstreamcli dump io.github.toherrmann.bankdesk --format=yaml | tee /tmp/app.yml
  grep -q "^Package: bankdesk" /tmp/app.yml
  grep -q "^ProjectLicense: MIT" /tmp/app.yml
  # ohne Entwickler zeigt KDE Discover „unbekannter Autor“
  grep -q "^Developer:" /tmp/app.yml
  echo "Debian 13: Installation und AppStream (Lizenz MIT, Entwickler) in Ordnung"
'

for image in fedora:latest rockylinux/rockylinux:9 rockylinux/rockylinux:10; do
  run "$image" '
    curl -fsSL "$URL/rpm/bankdesk.repo" | sed "s|$PUBLIC|$URL|" > /etc/yum.repos.d/bankdesk.repo
    dnf install -y -q bankdesk
    rpm -q bankdesk
    rpm -qi bankdesk | grep -E "^(Signature|License)"
    if rpm -qi bankdesk | grep -q "^Signature *: (none)"; then echo "Paket nicht signiert" >&2; exit 1; fi
    test -x /opt/bankdesk/bin/BankDesk
    # Menüeintrag als Datei des Pakets (Bug 14): ohne ihn findet GNOME Software BankDesk nicht
    test -f /usr/share/applications/bankdesk-BankDesk.desktop
    echo "$(. /etc/os-release; echo $PRETTY_NAME): Installation mit gpgcheck und repo_gpgcheck in Ordnung"
  '
done

# openSUSE: zypper liest dieselbe rpm-md-Quelle; die AppStream-Daten heißen dort appdata (build-repos.sh)
for image in registry.opensuse.org/opensuse/leap:16.0 registry.opensuse.org/opensuse/tumbleweed:latest; do
  run "$image" '
    zypper -n -q install -y curl > /dev/null
    # wie in der README mit --refresh: sonst aktualisiert weder zypper noch Discover (PackageKit) die Quelle selbst,
    # neue Versionen erschienen nicht (gemeldet unter openSUSE, 29.12.2026)
    curl -fsSL "$URL/rpm/bankdesk.repo" | sed "s|$PUBLIC|$URL|" > /tmp/bankdesk.repo
    zypper -n addrepo --refresh /tmp/bankdesk.repo
    zypper -x lr bankdesk | grep -q "autorefresh=\"1\""
    curl -fsSL "$URL/rpm/repodata/repomd.xml" | grep -q "<data type=\"appdata\">"
    zypper -n --gpg-auto-import-keys refresh bankdesk
    zypper -n -q install -y bankdesk
    rpm -q bankdesk
    rpm -qi bankdesk | grep -E "^(Signature|License)"
    if rpm -qi bankdesk | grep -q "^Signature *: (none)"; then echo "Paket nicht signiert" >&2; exit 1; fi
    test -x /opt/bankdesk/bin/BankDesk
    test -f /usr/share/applications/bankdesk-BankDesk.desktop
    echo "$(. /etc/os-release; echo $PRETTY_NAME): Installation mit zypper und Signaturprüfung in Ordnung"
  '
done
