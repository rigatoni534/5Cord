#!/usr/bin/env python3
"""Fetch Material Symbols Rounded icons as Android vector drawables.

    python3 tools/fetch_symbols.py app/src/main/res/drawable

For every mi_<name>.xml already in the folder (and every name in EXTRA) it writes
mi_<name>.xml (outlined, weight 400) and mi_<name>_fill.xml (filled), from Google's
Material Symbols (Apache 2.0). A few Material Icons names differ in Material Symbols: see RENAME.
"""
import os, re, sys, time, urllib.request

out = sys.argv[1]
RENAME = {
    "bookmark_border": "bookmark", "favorite_border": "favorite", "chat_bubble_outline": "chat_bubble",
    "insert_emoticon": "mood", "fiber_manual_record": "circle", "arrow_downward_small": "arrow_downward",
    "radio_button_unchecked": "radio_button_unchecked", "save_alt": "download", "insert_drive_file": "draft",
    "people": "group", "hourglass_empty": "hourglass_empty", "do_not_disturb_on": "do_not_disturb_on",
    "headset": "headphones", "headset_off": "headset_off", "add_reaction": "add_reaction",
}
EXTRA = ["home", "cloud", "interests", "more_horiz", "blur_on", "share", "login", "palette", "celebration", "bolt", "lock", "brightness_auto", "light_mode", "dark_mode", "wallpaper", "contrast", "looks", "send", "keyboard", "calendar_month", "today", "delete", "edit_note", "filter_list", "shield_person", "bookmark_remove", "person_remove", "block", "call", "videocam", "more_vert", "widgets", "bar_chart", "rocket_launch", "auto_awesome", "sports_esports", "language", "insights", "upload", "timer", "inbox", "chat_bubble", "dns", "explore", "mood", "keyboard_arrow_right", "arrow_forward",
         "light_mode", "dark_mode", "brightness_auto", "format_paint", "contrast", "text_fields", "dashboard_customize",
         "deployed_code", "lightbulb", "verified", "star_shine", "celebration", "waving_hand", "help",
         "accessibility_new", "data_usage", "wallpaper", "colors", "format_size", "touch_app", "language",
         "volume_mute", "auto_awesome_mosaic", "keep", "draw", "sentiment_satisfied", "account_box",
         "keyboard_arrow_up", "unfold_more", "notifications_paused", "mark_email_unread", "alternate_email",
         "chat_add_on", "forum", "groups", "person_search", "spa", "electric_bolt", "image_search", "add_photo_alternate",
         "speed", "public", "code", "privacy_tip", "key", "devices", "apps", "download", "upload", "sync", "cloud_off",
         "arrow_upward", "expand_less", "fingerprint", "qr_code_2", "qr_code_scanner", "password", "badge", "visibility", "login", "smartphone"]

def svg(name, fill):
    url = f"https://fonts.gstatic.com/s/i/short-term/release/materialsymbolsrounded/{name}/{'fill1' if fill else 'default'}/24px.svg"
    for i in range(4):
        try:
            return urllib.request.urlopen(url, timeout=30).read().decode()
        except urllib.error.HTTPError as e:
            if e.code == 404:
                return None
            time.sleep(2 ** i)
        except Exception:
            time.sleep(2 ** i)
    return None

def vector(s):
    paths = re.findall(r'<path d="([^"]+)"', s)
    body = "\n".join(f'    <path android:fillColor="@android:color/white" android:pathData="{d}"/>' for d in paths)
    return f'''<?xml version="1.0" encoding="utf-8"?>
<!-- Material Symbols Rounded (Apache 2.0), fetched by tools/fetch_symbols.py -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp" android:height="24dp"
    android:viewportWidth="960" android:viewportHeight="960"
    android:tint="?android:attr/colorControlNormal">
  <group android:translateY="960">
{body}
  </group>
</vector>
'''

names = sorted({f[3:-4] for f in os.listdir(out) if f.startswith("mi_") and f.endswith(".xml") and not f.endswith("_fill.xml")} | set(EXTRA))
missing = []
for n in names:
    src = RENAME.get(n, n)
    for fill in (False, True):
        s = svg(src, fill)
        if s is None:
            missing.append(f"{n}{' (fill)' if fill else ''}")
            continue
        with open(os.path.join(out, f"mi_{n}{'_fill' if fill else ''}.xml"), "w") as f:
            f.write(vector(s))
print(len(names), "icons;", "missing:", ", ".join(missing) or "none")
