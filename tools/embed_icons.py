#!/usr/bin/env python3
"""Embed the Bootstrap Icons MIT icon font and replace the app's hand-drawn icons."""
from pathlib import Path
import argparse
import base64
import json
import re

ICON_CLASS = {
    "MENU":"list", "FILE":"file-earmark", "FOLDER":"folder2-open", "BROWSER":"collection",
    "RECENT":"clock-history", "PLAYLIST":"music-note-list", "SEARCH":"search", "PLUS":"plus-lg",
    "TRASH":"trash3", "GRIDVIEW":"grid-3x3-gap", "LISTVIEW":"list-ul", "CLOSE":"x-lg",
    "CHEVRON":"chevron-right", "STAR":"star-fill", "PANO":"globe2",
    "RESETCAM":"arrow-counterclockwise", "IMAGE":"image", "STEREO":"badge-3d",
    "SCREEN":"display", "SLIDERS":"sliders", "ZOOMIN":"zoom-in", "SETTINGS":"gear",
    "TOUCH":"hand-index-thumb", "DRAG":"arrows-move", "PERF":"speedometer2",
    "DIAG":"activity", "INFO":"info-circle", "AUDIO":"music-note-beamed",
    "BACK":"arrow-left", "FULLSCR":"fullscreen", "PLAY":"play-fill", "PAUSE":"pause-fill",
    "PREV":"skip-start-fill", "NEXT":"skip-end-fill", "VOLHI":"volume-up-fill",
    "VOLMUTE":"volume-mute-fill", "FIT":"arrows-fullscreen", "ACTUAL":"aspect-ratio",
    "ROTATE":"arrow-clockwise", "REVROTATE":"arrow-repeat", "HORIZON":"compass",
    "GYRO":"phone-landscape", "PROJ":"box", "ZOOMOUT":"zoom-out",
    "VIDEO":"film", "MODEL3D":"box",
}
START = "/*__REPLAY_BOOTSTRAP_ICONS_START__*/"
END = "/*__REPLAY_BOOTSTRAP_ICONS_END__*/"


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--app", required=True)
    parser.add_argument("--css", required=True)
    parser.add_argument("--font", required=True)
    args = parser.parse_args()

    app_path, css_path, font_path = Path(args.app), Path(args.css), Path(args.font)
    app = app_path.read_text(encoding="utf-8")
    css = css_path.read_text(encoding="utf-8")
    font_b64 = base64.b64encode(font_path.read_bytes()).decode("ascii")

    face = re.search(r"@font-face\s*\{[^}]*\}", css)
    if not face:
        raise SystemExit("Bootstrap Icons CSS is missing its @font-face declaration.")
    face_css = re.sub(
        r"src\s*:[^;]+;",
        'src: url("data:font/woff2;base64,%s") format("woff2");' % font_b64,
        face.group(0),
        count=1,
    )
    css = css[:face.start()] + face_css + css[face.end():]

    available = set(re.findall(r"\.bi-([a-z0-9-]+)::before", css))
    missing = sorted({name for name in ICON_CLASS.values() if name not in available})
    if missing:
        raise SystemExit("Bootstrap Icons mapping missing: " + ", ".join(missing))

    match = re.search(r"const ICONS = (\{.*?\});", app, re.S)
    if not match:
        raise SystemExit("Could not locate embedded ICONS registry.")
    icons = json.loads(match.group(1))
    icon_keys = set(icons.get("UI", {})) | set(ICON_CLASS)
    icons["UI"] = {
        key: '<i class="bi bi-%s" aria-hidden="true"></i>' % ICON_CLASS.get(key, "question-circle")
        for key in sorted(icon_keys)
    }
    app = app[:match.start()] + "const ICONS = " + json.dumps(icons, separators=(",", ":")) + ";" + app[match.end():]

    if START in app and END in app:
        before, rest = app.split(START, 1)
        _, after = rest.split(END, 1)
        app = before + after
    style_end = app.find("</style>")
    if style_end < 0:
        raise SystemExit("Application stylesheet closing tag not found.")
    block = (
        "\n" + START + "\n" + css +
        "\n.icn{display:inline-flex;align-items:center;justify-content:center;}\n"
        ".icn i.bi{font-size:1.05em;line-height:1;vertical-align:0;}\n" +
        END + "\n"
    )
    app = app[:style_end] + block + app[style_end:]
    app_path.write_text(app, encoding="utf-8")
    print("Embedded Bootstrap Icons font (%d bytes) and %d glyph mappings." %
          (font_path.stat().st_size, len(icons["UI"])))


if __name__ == "__main__":
    main()
