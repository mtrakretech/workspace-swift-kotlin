#!/usr/bin/env python3
"""Writes the Android icon file from Lucide (ISC licence).

    npm pack lucide-static && tar xzf lucide-static-*.tgz
    tools/make-icons.py package/icon-nodes.json > android/app/src/main/kotlin/com/violakrd/workspace/ui/theme/Icons.kt
"""
import json
import pathlib
import sys
import xml.etree.ElementTree as xml

ICONS = {
    # name in the app: name in Lucide
    "Search": "search", "Bell": "bell", "Alarm": "alarm-clock", "Plus": "plus", "Close": "x",
    "Left": "chevron-left", "Right": "chevron-right", "Down": "chevron-down", "Back": "arrow-left",
    "Check": "check", "CheckAll": "check-check", "Eye": "eye", "EyeOff": "eye-off",
    "Camera": "camera", "Picture": "image", "Clapper": "clapperboard", "Message": "message-circle",
    "Folder": "folder", "Settings": "settings", "Pin": "map-pin", "Fingerprint": "fingerprint-pattern",
    "Clock": "clock", "Sun": "sun", "Moon": "moon", "Cloud": "cloud", "CloudSun": "cloud-sun", "CloudMoon": "cloud-moon",
    "Rain": "cloud-rain", "Drizzle": "cloud-drizzle", "Thunder": "cloud-lightning", "Snow": "cloud-snow", "Fog": "cloud-fog", "Wind": "wind",
    "Timer": "timer", "Brain": "brain", "Key": "key-round", "Drive": "hard-drive", "Note": "notebook-pen",
    "Panels": "layout-panel-top", "Crown": "crown", "Headset": "headset", "Chart": "chart-column", "Palette": "palette",
    "Share": "share-2", "Star": "star", "Megaphone": "megaphone", "Presentation": "presentation", "Letters": "type",
    "Link": "link", "Pictures": "images", "People": "users", "Briefcase": "briefcase-business", "SignOut": "log-out",
    "Shield": "shield", "Activity": "activity", "Screen": "monitor", "Archive": "archive", "Language": "languages",
    "Database": "database", "Offline": "wifi-off", "Refresh": "refresh-cw", "Pencil": "pencil", "Trash": "trash",
    "Send": "send", "Outside": "external-link", "File": "file", "Clip": "paperclip", "Lock": "lock", "Sparkles": "sparkles",
    "Page": "file-text", "AddPerson": "user-plus", "Mail": "mail", "Download": "download", "Upload": "upload", "Undo": "undo-2",
    "Globe": "globe", "Filter": "list-filter", "Warning": "circle-exclamation-point", "Done": "circle-check", "More": "ellipsis",
    "Snowflake": "snowflake", "Heart": "heart", "Person": "user", "Calendar": "calendar-days",
    "SignIn": "log-in", "Inbox": "inbox", "Video": "video", "Up": "arrow-up", "CloudOff": "cloud-off", "Printer": "printer", "Music": "music",
    "Bold": "bold", "Italic": "italic", "Heading": "heading", "Bullets": "list", "Numbers": "list-ordered", "Checks": "list-checks",
    "Table": "table-2", "Marker": "highlighter", "Eraser": "eraser", "Minus": "minus", "Arrow": "arrow-up-right", "Square": "square",
    "Circle": "circle", "Scan": "scan-line", "Compose": "square-pen", "Play": "play", "Pause": "pause",
    "Washer": "washing-machine", "Boxes": "boxes", "Gift": "gift", "Fork": "utensils", "Dumbbell": "dumbbell", "Coffee": "coffee", "Glass": "glass-water",
    "Flower": "flower-2", "Armchair": "armchair", "Building": "building-2", "Car": "car", "Gem": "gem", "Chip": "cpu", "Pulse": "heart-pulse", "Shirt": "shirt",
    "School": "graduation-cap", "Plane": "plane", "Bed": "bed-double", "Bank": "landmark", "Paw": "paw-print", "Game": "gamepad-2", "Package": "package",
    "Wrench": "wrench", "Bag": "shopping-bag", "Bulb": "lightbulb", "Code": "code-xml", "Store": "store", "Phone": "phone", "Copy": "copy", "Order": "arrow-down-wide-narrow",
    "Scissors": "scissors", "Hand": "hand", "Redo": "redo-2", "Fit": "maximize", "Grid": "grid-3x3", "Library": "library", "Arrange": "layout-dashboard", "Cards": "layout-grid", "Sticky": "sticky-note", "Speaker": "volume-2", "Branch": "git-branch", "History": "history", "Plug": "plug", "Pdf": "file-text", "Book": "book-open",
    "Bookmark": "bookmark", "At": "at-sign", "Ask": "message-circle-question-mark", "Hourglass": "hourglass", "Locate": "locate-fixed", "Smile": "smile", "Flash": "zap", "FlashOff": "zap-off",
    "AlignCenter": "text-align-center", "AlignLeft": "text-align-start", "AlignRight": "text-align-end", "SpeakerOff": "volume-x", "Expand": "chevron-up", "Grip": "grip-vertical",
    "Mic": "mic", "Reply": "reply", "Forward": "forward", "Needle": "pin", "NeedleOff": "pin-off", "BellOff": "bell-off", "BellRing": "bell-ring", "Keyboard": "keyboard", "Unlock": "lock-open", "Leaf": "leaf", "Ball": "volleyball",
    "Marked": "message-circle-dashed", "RemovePerson": "user-minus",
}


def number(value):
    text = f"{float(value):.3f}".rstrip("0").rstrip(".")
    return text or "0"


def path(kind, a):
    n = lambda key, default=0: float(a.get(key, default))
    if kind == "path":
        return a["d"]
    if kind == "line":
        return f"M{number(n('x1'))} {number(n('y1'))}L{number(n('x2'))} {number(n('y2'))}"
    if kind in ("polyline", "polygon"):
        points = a["points"].replace(",", " ").split()
        text = "M" + "L".join(f"{x} {y}" for x, y in zip(points[::2], points[1::2]))
        return text + ("Z" if kind == "polygon" else "")
    if kind in ("circle", "ellipse"):
        cx, cy = n("cx"), n("cy")
        rx, ry = (n("r"), n("r")) if kind == "circle" else (n("rx"), n("ry"))
        r = f"{number(rx)} {number(ry)}"
        return f"M{number(cx - rx)} {number(cy)}a{r} 0 1 0 {number(2 * rx)} 0a{r} 0 1 0 {number(-2 * rx)} 0Z"
    if kind == "rect":
        x, y, w, h = n("x"), n("y"), n("width"), n("height")
        r = min(n("rx", a.get("ry", 0)), w / 2, h / 2)
        q = number(r)
        return (f"M{number(x + r)} {number(y)}h{number(w - 2 * r)}a{q} {q} 0 0 1 {q} {q}v{number(h - 2 * r)}a{q} {q} 0 0 1 -{q} {q}"
                f"h{number(2 * r - w)}a{q} {q} 0 0 1 -{q} -{q}v{number(2 * r - h)}a{q} {q} 0 0 1 {q} -{q}Z")
    raise SystemExit(f"Unknown shape {kind}")


nodes = json.load(open(sys.argv[1]))
# The list leaves out a few icons whose drawings are in the package.
for lucide in ICONS.values():
    drawing = pathlib.Path(sys.argv[1]).parent / "icons" / f"{lucide}.svg"
    if lucide not in nodes and drawing.exists():
        nodes[lucide] = [(shape.tag.split("}")[-1], shape.attrib) for shape in xml.parse(drawing).getroot()]
missing = [lucide for lucide in ICONS.values() if lucide not in nodes]
if missing:
    raise SystemExit(f"Not in this Lucide version: {', '.join(missing)}")

print('''// Written by tools/make-icons.py. The shapes are from Lucide, ISC licence, https://lucide.dev/license
package com.violakrd.workspace.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

object Icons {''')
for name, lucide in ICONS.items():
    shapes = "".join(f'\n        "{path(kind, attributes)}",' for kind, attributes in nodes[lucide])
    print(f'    val {name}: ImageVector by outlined("{name}",{shapes}\n    )')
print('''}

private fun outlined(name: String, vararg shapes: String): Lazy<ImageVector> = lazy(LazyThreadSafetyMode.NONE) {
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        shapes.forEach { shape ->
            addPath(
                pathData = addPathNodes(shape),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.75f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
    }.build()
}''')
