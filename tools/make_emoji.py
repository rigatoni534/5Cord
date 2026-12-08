#!/usr/bin/env python3
"""Build app/src/main/assets/emoji.tsv from GitHub's gemoji database.

Usage: python3 tools/make_emoji.py path/to/emoji.json
(download https://raw.githubusercontent.com/github/gemoji/master/db/emoji.json first)

Each line: category-index TAB unicode-version TAB emoji TAB alias,alias,...
The app hides emoji newer than what the phone's font can draw.
"""
import json, sys, os

CATS = ["Smileys & Emotion", "People & Body", "Animals & Nature", "Food & Drink",
        "Travel & Places", "Activities", "Objects", "Symbols", "Flags"]

def main(src):
    data = json.load(open(src, encoding="utf-8"))
    out = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "assets", "emoji.tsv")
    n = 0
    with open(out, "w", encoding="utf-8", newline="\n") as f:
        for e in data:
            cat = CATS.index(e["category"])
            ver = e.get("unicode_version") or "0"
            aliases = [a for a in e["aliases"] if a]
            if not aliases:
                continue
            f.write("%d\t%s\t%s\t%s\n" % (cat, ver, e["emoji"], ",".join(aliases)))
            n += 1
    print("wrote", n, "emoji to", os.path.normpath(out))

if __name__ == "__main__":
    main(sys.argv[1])
