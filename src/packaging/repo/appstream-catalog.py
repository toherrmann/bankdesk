#!/usr/bin/env python3
"""AppStream-Katalog der Paketquellen (Feature 42) aus der Metainfo-Datei der Linux-Pakete.

GNOME Software zeigt Lizenz, Beschreibung und Symbol einer App aus Paketquellen nur über einen Katalog der Quelle:
DEP-11 (YAML) für apt, Katalog-XML für dnf. Für eine lokale .deb-Datei liest es keine Metainfo, und PackageKit meldet
unter Debian als Lizenz immer "unknown" (Bug 13). Apps ohne Symbol blendet GNOME Software aus, deshalb sind die
Symbole Pflicht.

Aufruf: appstream-catalog.py METAINFO VERSION DATUM ICON64 ICON128 AUSGABEORDNER
Schreibt in AUSGABEORDNER:
  Components-amd64.yml(.gz), icons-64x64.tar(.gz), icons-128x128.tar(.gz)   (apt, dists/stable/main/dep11)
  appstream.xml(.gz), appstream-icons.tar.gz                                (dnf, per modifyrepo_c)
"""
import datetime
import gzip
import io
import re
import sys
import tarfile
import xml.etree.ElementTree as ET

import yaml

LANG = "{http://www.w3.org/XML/1998/namespace}lang"
PACKAGE = "bankdesk"
# Zusätzlich zu den Symbolen im Katalog: apt lädt die Symbol-Archive nur, wenn ein Programm sie einschaltet
# (50appstream: DEP-11-icons DefaultEnabled "false"); ein Symbol per URL holt GNOME Software selbst.
REMOTE_ICON = ("https://toherrmann.github.io/bankdesk/assets/bankdesk.png", 256)
ORIGIN = "bankdesk"


def text(element):
    return re.sub(r"\s+", " ", "".join(element.itertext())).strip()


def localized(root, tag):
    """Einfache Felder (name, summary) je Sprache; "C" ist der Text ohne xml:lang."""
    values = {}
    for element in root.findall(tag):
        values[element.get(LANG, "C")] = text(element)
    return values


def descriptions(root):
    """Beschreibung je Sprache: Absätze und Listenpunkte ohne xml:lang gehören zu "C", sonst zu ihrer Sprache."""
    description = root.find("description")
    langs = {"C"} | {e.get(LANG) for e in description.iter() if e.get(LANG)}
    result = {}
    for lang in sorted(langs):
        def keep(element):
            return element.get(LANG, "C") == lang
        parts = []
        for child in description:
            if child.tag == "p" and keep(child):
                parts.append("<p>%s</p>" % text(child))
            elif child.tag in ("ul", "ol"):
                items = ["<li>%s</li>" % text(li) for li in child.findall("li") if keep(li)]
                if items:
                    parts.append("<%s>%s</%s>" % (child.tag, "".join(items), child.tag))
        result[lang] = "\n".join(parts)
    return result


def dep11_screenshot(screenshot):
    """Screenshot der Metainfo als DEP-11-Eintrag (Bild per URL, Beschriftung je Sprache)."""
    image = screenshot.find("image")
    entry = {}
    if screenshot.get("type") == "default":
        entry["default"] = True
    captions = localized(screenshot, "caption")
    if captions:
        entry["caption"] = captions
    entry["source-image"] = {"url": image.text.strip(), "width": int(image.get("width")),
                             "height": int(image.get("height"))}
    return entry


def main(metainfo, version, date, icon64, icon128, out):
    root = ET.parse(metainfo).getroot()
    component_id = root.findtext("id")
    icon_file = "%s_%s.png" % (PACKAGE, component_id)
    timestamp = int(datetime.datetime.strptime(date, "%Y-%m-%d")
                    .replace(tzinfo=datetime.timezone.utc).timestamp())
    names = localized(root, "name")
    summaries = localized(root, "summary")
    texts = descriptions(root)
    urls = {u.get("type"): u.text.strip() for u in root.findall("url")}
    categories = [c.text.strip() for c in root.findall("categories/category")]
    launchables = [l.text.strip() for l in root.findall("launchable") if l.get("type") == "desktop-id"]
    license_id = root.findtext("project_license").strip()
    # Entwickler: ohne ihn zeigt KDE Discover „unbekannter Autor“ (gemeldet unter openSUSE, 29.12.2026)
    developer = root.find("developer")
    developer_id = developer.get("id")
    developer_names = localized(developer, "name")
    icons = {64: icon64, 128: icon128}
    screenshots = root.findall("screenshots/screenshot")

    # --- DEP-11 (apt) ---
    header = {"File": "DEP-11", "Version": "1.0", "Origin": ORIGIN}
    component = {
        "Type": root.get("type"),
        "ID": component_id,
        "Package": PACKAGE,
        "Name": names,
        "Summary": summaries,
        "Description": texts,
        "ProjectLicense": license_id,
        "Developer": {"id": developer_id, "name": developer_names},
        "DeveloperName": dict(developer_names),
        "Categories": categories,
        "Url": urls,
        "Launchable": {"desktop-id": launchables},
        "Icon": {"cached": [{"name": icon_file, "width": s, "height": s} for s in sorted(icons)],
                 "remote": [{"url": REMOTE_ICON[0], "width": REMOTE_ICON[1], "height": REMOTE_ICON[1]}]},
        "Releases": [{"version": version, "type": "stable", "unix-timestamp": timestamp}],
    }
    if screenshots:
        component["Screenshots"] = [dep11_screenshot(s) for s in screenshots]
    dump = "---\n" + yaml.safe_dump(header, sort_keys=False, allow_unicode=True) + \
           "---\n" + yaml.safe_dump(component, sort_keys=False, allow_unicode=True, width=1000)
    write_gzip(out + "/Components-amd64.yml.gz", dump.encode("utf-8"))
    for size, path in icons.items():
        write_tar(out + "/icons-%dx%d.tar.gz" % (size, size), {icon_file: path})

    # --- Katalog-XML (dnf) ---
    components = ET.Element("components", {"version": "1.0", "origin": ORIGIN})
    c = ET.SubElement(components, "component", {"type": root.get("type")})
    ET.SubElement(c, "id").text = component_id
    ET.SubElement(c, "pkgname").text = PACKAGE
    for tag, values in (("name", names), ("summary", summaries)):
        for lang, value in values.items():
            ET.SubElement(c, tag, {} if lang == "C" else {LANG: lang}).text = value
    for lang, value in texts.items():
        description = ET.fromstring("<description>%s</description>" % value)
        if lang != "C":
            description.set(LANG, lang)
        c.append(description)
    for size in sorted(icons):
        ET.SubElement(c, "icon", {"type": "cached", "width": str(size), "height": str(size)}).text = icon_file
    ET.SubElement(c, "icon", {"type": "remote", "width": str(REMOTE_ICON[1]),
                              "height": str(REMOTE_ICON[1])}).text = REMOTE_ICON[0]
    ET.SubElement(c, "project_license").text = license_id
    c.append(developer)
    # ältere Leser (AppStream < 1.0) kennen nur developer_name
    for lang, value in developer_names.items():
        ET.SubElement(c, "developer_name", {} if lang == "C" else {LANG: lang}).text = value
    for kind, url in urls.items():
        ET.SubElement(c, "url", {"type": kind}).text = url
    cats = ET.SubElement(c, "categories")
    for category in categories:
        ET.SubElement(cats, "category").text = category
    for launchable in launchables:
        ET.SubElement(c, "launchable", {"type": "desktop-id"}).text = launchable
    if screenshots:
        # Bilder liegen auf der Projektseite (docs/screenshots), der Katalog verweist nur per URL darauf
        shots = ET.SubElement(c, "screenshots")
        for screenshot in screenshots:
            shots.append(screenshot)
    releases = ET.SubElement(c, "releases")
    ET.SubElement(releases, "release", {"version": version, "timestamp": str(timestamp), "type": "stable"})
    ET.indent(components)
    data = ET.tostring(components, encoding="utf-8", xml_declaration=True)
    write_gzip(out + "/appstream.xml.gz", data)
    write_tar(out + "/appstream-icons.tar.gz",
              {"%dx%d/%s" % (s, s, icon_file): path for s, path in icons.items()}, plain=False)


def write_gzip(path, data, plain=True):
    """Schreibt PATH (.gz) und daneben die unkomprimierte Fassung: apt lädt eine Datei nur, wenn die Release-Datei
    auch den unkomprimierten Namen aufführt (wie Ubuntu: Components-amd64.yml neben .yml.gz)."""
    if plain:
        with open(path[:-3], "wb") as f:
            f.write(data)
    # feste Zeit, damit gleicher Inhalt gleiche Prüfsummen ergibt
    with open(path, "wb") as raw, gzip.GzipFile(fileobj=raw, mode="wb", mtime=0) as gz:
        gz.write(data)


def write_tar(path, members, plain=True):
    buffer = io.BytesIO()
    with tarfile.open(fileobj=buffer, mode="w") as tar:
        for name, source in members.items():
            with open(source, "rb") as f:
                data = f.read()
            info = tarfile.TarInfo(name)
            info.size = len(data)
            info.mode = 0o644
            tar.addfile(info, io.BytesIO(data))
    write_gzip(path, buffer.getvalue(), plain)


if __name__ == "__main__":
    if len(sys.argv) != 7:
        sys.exit(__doc__)
    main(*sys.argv[1:])
