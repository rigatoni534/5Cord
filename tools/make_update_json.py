#!/usr/bin/env python3
"""Write update.json for the download page (Pages branch), which the in-app updater reads.

    python3 tools/make_update_json.py app/build/outputs/apk/release/app-release.apk > update.json

Version from version.properties, notes from the newest CHANGELOG.md section.
"""
import hashlib, json, os, re, sys

root = os.path.join(os.path.dirname(__file__), "..")
apk = sys.argv[1]
props = dict(l.strip().split("=", 1) for l in open(os.path.join(root, "version.properties")) if "=" in l)
log = re.sub(r"(?s)<!--.*?-->", "", open(os.path.join(root, "CHANGELOG.md"), encoding="utf-8").read())
sections = re.split(r"(?m)^## ", log)[1:]
notes = ""
for s in sections:
    head, _, body = s.partition("\n")
    if head.strip() == props["VERSION_NAME"]:
        # plain text for the update dialog: drop **bold** and the date line
        lines = [l for l in body.strip().splitlines() if not re.match(r"^\*[^*].*\*$", l.strip())]
        notes = re.sub(r"\*\*(.+?)\*\*", r"\1", "\n".join(lines)).strip()
data = open(apk, "rb").read()
name = props["VERSION_NAME"]
# 5Cord 4.0.0 and older compare "version" as dotted numbers: "X" must read as 10 there.
version = name if name[:1].isdigit() else re.sub(r"^X", "10", name) + " (" + name + ")"
print(json.dumps({
    "version": version,
    "name": name,
    "versionCode": int(props["VERSION_CODE"]),
    "apk": os.environ.get("APK_NAME", "5Cord.apk"),
    "sha256": hashlib.sha256(data).hexdigest(),
    "size": len(data),
    "notes": notes,
    "page": os.environ.get("PAGE_URL", "https://rigatoni534.github.io/5Cord/"),
}, indent=2, ensure_ascii=False))
