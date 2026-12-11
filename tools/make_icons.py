#!/usr/bin/env python3
"""Fetch Google's Material Icons (Apache 2.0) and write them as Android VectorDrawables.

    python3 tools/make_icons.py

Icons land in app/src/main/res/drawable/mi_<name>.xml, filled white; views tint them.
"""
import os, re, sys, urllib.request

BASE = "https://raw.githubusercontent.com/google/material-design-icons/master/src/{cat}/{name}/{style}/24px.svg"
CATS = ["action", "alert", "av", "communication", "content", "device", "editor", "file",
        "hardware", "image", "maps", "navigation", "notification", "places", "social", "toggle"]

ICONS = [
    "arrow_back", "more_vert", "person_add", "block", "emoji_emotions", "do_not_disturb_on",
    "search", "send", "attach_file", "add_circle", "insert_emoticon", "add_reaction", "close",
    "settings", "chat", "push_pin", "people", "group", "person", "refresh", "arrow_downward",
    "forum", "lock", "photo", "movie", "insert_drive_file", "photo_camera", "photo_library",
    "reply", "edit", "delete", "content_copy", "tag", "play_arrow", "gif", "account_circle",
    "share", "chevron_right", "subdirectory_arrow_right", "add", "campaign", "star",
    "volume_up", "chat_bubble_outline", "link", "logout", "check", "label", "notifications",
    # v3
    "palette", "notifications_off", "storage", "tune", "info", "security", "bookmark",
    "bookmark_border", "screenshot", "forward", "mark_chat_read", "mark_chat_unread",
    "alternate_email", "poll", "group_add", "exit_to_app", "sticky_note_2", "schedule",
    "folder", "visibility_off", "mic", "pause", "save_alt", "image", "flash_on", "manage_accounts",
    "keyboard_arrow_down", "playlist_add_check", "crop_free", "add_link", "badge", "smartphone",
    "dashboard", "radio_button_unchecked", "check_circle", "drag_handle", "notifications_active",
    # 3.3
    "mic_off", "headset_off", "timer", "terminal", "videocam", "folder_open",
    "graphic_eq", "smart_button", "history", "favorite", "favorite_border", "expand_more",
    # 3.4
    "warning", "stop", "fiber_manual_record", "fullscreen", "open_in_new", "new_releases", "map", "rotate_right",
    # 3.8 voice
    "call", "call_end", "headset", "volume_off", "phone_in_talk",
    "videocam_off", "screen_share", "switch_camera",
    # 3.11 servers
    "event", "explore", "gavel", "shield", "rocket_launch", "person_remove", "checklist",
    "admin_panel_settings", "list", "receipt_long", "hourglass_empty", "location_on", "add_task",
]

OUT = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "res", "drawable")


def fetch(name):
    for cat in CATS:
        url = BASE.format(cat=cat, name=name, style="materialicons")
        try:
            with urllib.request.urlopen(url, timeout=20) as r:
                return r.read().decode("utf-8")
        except Exception:
            continue
    return None


TOKEN = re.compile(r"[MmZzLlHhVvCcSsQqTtAa]|[-+]?(?:\d+\.?\d*|\.\d+)(?:[eE][-+]?\d+)?")


def normalize(d):
    """Android 5.0's path parser mishandles compact SVG numbers like ".5.5" or "1-2":
    re-emit every command and number separated by a space."""
    out = []
    for t in TOKEN.findall(d):
        # leading-dot numbers (".5", "-.82") crash some old parsers: write "0.5", "-0.82"
        t = re.sub(r"^([-+]?)\.", r"\g<1>0.", t)
        out.append(t)
    return " ".join(out)


def to_vector(svg):
    paths = []
    for m in re.finditer(r"<path([^>]*)/?>", svg):
        attrs = m.group(1)
        d = re.search(r'\sd="([^"]+)"', attrs)
        if not d or 'fill="none"' in attrs:
            continue
        op = re.search(r'opacity="([0-9.]+)"', attrs)
        paths.append((d.group(1), op.group(1) if op else None))
    for m in re.finditer(r"<circle([^>]*)/?>", svg):
        a = dict(re.findall(r'(\w+)="([^"]+)"', m.group(1)))
        cx, cy, r = float(a["cx"]), float(a["cy"]), float(a["r"])
        paths.append(("M%s,%sm-%s,0a%s,%s 0 1,0 %s,0a%s,%s 0 1,0 -%s,0" % (cx, cy, r, r, r, 2 * r, r, r, 2 * r), None))
    for m in re.finditer(r"<rect([^>]*)/?>", svg):
        attrs = m.group(1)
        if 'fill="none"' in attrs:
            continue
        a = dict(re.findall(r'([\w-]+)="([^"]+)"', attrs))
        x, y, w, h = (float(a.get(k, 0)) for k in ("x", "y", "width", "height"))
        t = re.search(r"matrix\(([^)]+)\)", a.get("transform", ""))
        ma, mb, mc, md, me, mf = [float(v) for v in t.group(1).replace(",", " ").split()] if t else (1, 0, 0, 1, 0, 0)
        pts = [(ma * px + mc * py + me, mb * px + md * py + mf) for px, py in ((x, y), (x + w, y), (x + w, y + h), (x, y + h))]
        paths.append(("M%.2f,%.2fL%.2f,%.2fL%.2f,%.2fL%.2f,%.2fZ" % tuple(v for p in pts for v in p), None))
    if not paths:
        raise ValueError("icon has no shapes this script understands")
    body = ""
    for d, op in paths:
        alpha = ' android:fillAlpha="%s"' % op if op else ""
        body += '    <path android:fillColor="#FFFFFFFF"%s android:pathData="%s" />\n' % (alpha, normalize(d))
    return ('<?xml version="1.0" encoding="utf-8"?>\n'
            '<!-- Material Icons by Google, Apache License 2.0 -->\n'
            '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
            '    android:width="24dp" android:height="24dp" android:viewportWidth="24" android:viewportHeight="24">\n'
            + body + '</vector>\n')


def main():
    missing = []
    for name in ICONS:
        svg = fetch(name)
        if svg is None:
            missing.append(name)
            continue
        with open(os.path.join(OUT, "mi_%s.xml" % name), "w") as f:
            f.write(to_vector(svg))
    if missing:
        print("not found:", ", ".join(missing))
        sys.exit(1)
    print("wrote %d icons" % len(ICONS))


if __name__ == "__main__":
    main()
