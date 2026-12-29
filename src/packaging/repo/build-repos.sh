#!/usr/bin/env bash
# Paketquellen für Linux (Feature 42): apt und dnf im Arbeitsstand des R2-Buckets bauen und signieren.
#
#   build-repos.sh PAKETE BUCKET FINGERABDRUCK URL
#
# PAKETE        Ordner mit dem neuen .deb und .rpm (Release-Artefakt pakete-Linux)
# BUCKET        Arbeitsordner mit dem bisherigen Inhalt des Buckets (leer beim ersten Mal und bei PRs)
# FINGERABDRUCK Signierschlüssel im gpg-Schlüsselbund des Aufrufers (GNUPGHOME)
# URL           öffentliche Adresse des Buckets ohne / am Ende (vars.REPO_URL bzw. Testserver)
#
# Ergebnis im BUCKET:
#   bankdesk.asc                       öffentlicher Schlüssel
#   apt/bankdesk.sources               Quelle für /etc/apt/sources.list.d (deb822)
#   apt/dists/stable/…                 Release, InRelease, Release.gpg, Packages, DEP-11 (AppStream; unkomprimiert und .gz)
#   apt/pool/main/b/bankdesk/*.deb     die letzten $KEEP Versionen
#   rpm/bankdesk.repo                  Quelle für /etc/yum.repos.d
#   rpm/repodata/…                     createrepo_c, appstream, repomd.xml.asc
#   rpm/packages/*.rpm                 die letzten $KEEP Versionen, mit rpmsign signiert
# Neu signiert wird nur das neue .rpm; ältere sind es schon. Das signierte .rpm kommt zusätzlich nach
# PAKETE/signiert (Name wie im Release), damit das GitHub-Release dasselbe .rpm enthält wie die Quelle.
set -euo pipefail

packages=$(realpath "$1")
bucket=$(realpath "$2")
key=$3
url=${4%/}
here=$(dirname "$(realpath "$0")")
project=$(realpath "$here/../../..")
keep=3

deb=$(find "$packages" -maxdepth 1 -name '*.deb' | head -n 1)
rpm=$(find "$packages" -maxdepth 1 -name '*.rpm' | head -n 1)
[[ -n "$deb" && -n "$rpm" ]] || { echo "Kein .deb oder .rpm in $packages" >&2; exit 1; }
version=$(dpkg-deb -f "$deb" Version)
[[ "$version" == "$(rpm -qp --qf '%{VERSION}' "$rpm")" ]] || { echo "Versionen von .deb und .rpm verschieden" >&2; exit 1; }

# Älteste Versionen entfernen, bis $keep übrig sind (Versionen X.Y.Z, sort -V reicht)
prune() {
  local dir=$1 pattern=$2
  find "$dir" -maxdepth 1 -name "$pattern" -printf '%f\n' | sort -V | head -n "-$keep" |
    while read -r old; do echo "entferne $old"; rm -f "$dir/$old"; done
}

# --- Pakete ---
pool="$bucket/apt/pool/main/b/bankdesk"
mkdir -p "$pool" "$bucket/rpm/packages" "$packages/signiert"
cp "$deb" "$pool/bankdesk_${version}_amd64.deb"
signed_rpm="$bucket/rpm/packages/bankdesk-$version-1.x86_64.rpm"
cp "$rpm" "$signed_rpm"
# rpm 6 signiert sonst nur im neuen Format (OpenPGP-Tag), das rpm 4 (Rocky/RHEL 9) nicht liest: „is not signed“.
# --rpmv4 schreibt die herkömmliche Signatur, die alle Versionen kennen.
rpm --version >&2
v4=()
rpmsign --help 2>&1 | grep -q -- '--rpmv4' && v4=(--rpmv4)
rpmsign --define "_gpg_name $key" "${v4[@]}" --addsign "$signed_rpm" > /dev/null
# Signatur vorhanden? Ohne den Schlüssel in der rpm-Datenbank meldet rpm -Kv NOKEY und Exit 1; das genügt hier,
# geprüft wird die Signatur im Container-Test (dnf mit gpgcheck). RSAHEADER füllt rpm 4.20 nicht mehr.
check=$(rpm -Kv "$signed_rpm" 2>&1 || true)
echo "$check" >&2
grep -qiE "signature, key (ID|fingerprint)" <<< "$check" || { echo ".rpm nicht signiert" >&2; exit 1; }
cp "$signed_rpm" "$packages/signiert/$(basename "$rpm")"
prune "$pool" 'bankdesk_*_amd64.deb'
prune "$bucket/rpm/packages" 'bankdesk-*.x86_64.rpm'

# --- AppStream (Version und Datum der neuen Ausgabe) ---
catalog=$(mktemp -d)
python3 -I "$here/appstream-catalog.py" "$project/src/packaging/linux/io.github.toherrmann.bankdesk.metainfo.xml" \
  "$version" "$(date -u +%F)" "$project/src/main/resources/icons/bankdesk-64.png" \
  "$project/src/main/resources/icons/bankdesk-128.png" "$catalog"

# --- apt ---
cd "$bucket/apt"
dists=dists/stable
rm -rf "$dists"
mkdir -p "$dists/main/binary-amd64" "$dists/main/dep11"
apt-ftparchive packages pool > "$dists/main/binary-amd64/Packages"
gzip -9n -k "$dists/main/binary-amd64/Packages"
cp "$catalog"/Components-amd64.yml* "$catalog"/icons-*.tar* "$dists/main/dep11/"
apt-ftparchive \
  -o APT::FTPArchive::Release::Origin=BankDesk \
  -o APT::FTPArchive::Release::Label=BankDesk \
  -o APT::FTPArchive::Release::Suite=stable \
  -o APT::FTPArchive::Release::Codename=stable \
  -o APT::FTPArchive::Release::Architectures=amd64 \
  -o APT::FTPArchive::Release::Components=main \
  -o APT::FTPArchive::Release::Description="BankDesk – Online-Banking für den Desktop" \
  release "$dists" > "$catalog/Release"
mv "$catalog/Release" "$dists/Release"
gpg --batch --yes --local-user "$key" --digest-algo SHA512 --clearsign -o "$dists/InRelease" "$dists/Release"
gpg --batch --yes --local-user "$key" --digest-algo SHA512 --armor --detach-sign -o "$dists/Release.gpg" "$dists/Release"
cat > bankdesk.sources <<EOF
Types: deb
URIs: $url/apt
Suites: stable
Components: main
Signed-By: /etc/apt/keyrings/bankdesk.asc
EOF

# --- dnf ---
cd "$bucket/rpm"
rm -rf repodata
createrepo_c --quiet --general-compress-type=gz .
modifyrepo_c --mdtype=appstream --compress-type=gz "$catalog/appstream.xml" repodata
modifyrepo_c --mdtype=appstream-icons --no-compress "$catalog/appstream-icons.tar.gz" repodata
# Dieselben Daten unter den Namen von openSUSE (PackageKit-zypp liest appdata/appdata-icons, wie die Quellen von
# Leap und Tumbleweed); als eigene Dateien, sonst zeigten zwei Einträge auf dieselbe Datei
cp "$catalog/appstream.xml" "$catalog/appdata.xml"
cp "$catalog/appstream-icons.tar.gz" "$catalog/appdata-icons.tar.gz"
modifyrepo_c --mdtype=appdata --compress-type=gz "$catalog/appdata.xml" repodata
modifyrepo_c --mdtype=appdata-icons --no-compress "$catalog/appdata-icons.tar.gz" repodata
gpg --batch --yes --local-user "$key" --digest-algo SHA512 --armor --detach-sign -o repodata/repomd.xml.asc repodata/repomd.xml
cat > bankdesk.repo <<EOF
[bankdesk]
name=BankDesk
baseurl=$url/rpm
enabled=1
gpgcheck=1
repo_gpgcheck=1
gpgkey=$url/bankdesk.asc
EOF

gpg --armor --export "$key" > "$bucket/bankdesk.asc"
rm -rf "$catalog"
echo "Paketquellen für $version gebaut: $(find "$bucket" -type f | wc -l) Dateien"
