#!/usr/bin/env python3
"""Builds the walkthroughs in walkthroughs/ from tools/walkthroughs/walkthroughs.json.

  python3 tools/walkthroughs/build.py

- Screenshots: tools/walkthroughs/raw/<name>.png (1600x900, not in git) are
  converted to walkthroughs/media/<name>.webp when the PNG is newer.
- Narration: one MP3 per scene, named by a hash of voice, speed and the spoken
  text, so only changed scenes are read again. Missing clips are made with
  Kokoro through tts.py, run with $KOKORO_PYTHON (default: python3), and need
  ffmpeg. Clips no longer used are deleted. walkthroughs/audio/index.json keeps
  each clip's length, so a build without changed narration needs neither.
- Pages: walkthroughs/<id>.html, played by walkthroughs/player.js. The upgrade
  page embeds them with ?embed.
"""
import hashlib
import html
import json
import os
import subprocess
import sys
import tempfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent.parent
OUT = ROOT / "walkthroughs"
RAW = HERE / "raw"
MEDIA = OUT / "media"
AUDIO = OUT / "audio"
INDEX = AUDIO / "index.json"


def clip_id(voice, speed, say):
	return hashlib.sha1(f"{voice}|{speed}|{say}".encode()).hexdigest()[:12]


def webp(name):
	src = RAW / f"{name}.png"
	dst = MEDIA / f"{name}.webp"

	if src.exists() and (not dst.exists() or dst.stat().st_mtime < src.stat().st_mtime):
		from PIL import Image

		MEDIA.mkdir(parents=True, exist_ok=True)
		Image.open(src).convert("RGB").save(dst, "WEBP", quality=82, method=6)
		print("media:", dst.relative_to(ROOT))

	if not dst.exists():
		sys.exit(f"Missing screenshot: {src.relative_to(ROOT)}")

	return f"media/{name}.webp"


def make_audio(voice, speed, todo):
	"""todo: {clip id: spoken text}. Writes the MP3s and returns their lengths."""
	lengths = {}

	if not todo:
		return lengths

	AUDIO.mkdir(parents=True, exist_ok=True)

	with tempfile.TemporaryDirectory() as tmp:
		clips = [[say, os.path.join(tmp, cid + ".wav")] for cid, say in todo.items()]
		python = os.environ.get("KOKORO_PYTHON", sys.executable)
		job = json.dumps({"voice": voice, "speed": speed, "clips": clips})

		subprocess.run([python, str(HERE / "tts.py")], input=job, text=True, check=True)

		for cid in todo:
			mp3 = AUDIO / f"{cid}.mp3"

			subprocess.run(
				["ffmpeg", "-loglevel", "error", "-y", "-i", os.path.join(tmp, cid + ".wav"),
				 "-ac", "1", "-ar", "24000", "-b:a", "48k", "-map_metadata", "-1", str(mp3)],
				check=True)
			out = subprocess.run(
				["ffprobe", "-v", "error", "-show_entries", "format=duration", "-of", "csv=p=0", str(mp3)],
				capture_output=True, text=True, check=True)
			lengths[cid] = round(float(out.stdout.strip()), 2)
			print("audio:", mp3.relative_to(ROOT), lengths[cid], "s")

	return lengths


def page(conf, wt, data):
	e = html.escape
	title = wt["title"]
	n = wt["step"]
	anchor = f"../#step{n}"
	items = "".join(
		f'<li><a href="{e(s["href"])}">{e(s["chip"])} · {e(s["title"])}</a> {e(s["cap"])}</li>'
		for s in data["scenes"])
	js = json.dumps(data, ensure_ascii=False, separators=(",", ":")).replace("</", "<\\/")

	return f"""<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>{e(title)} · {e(conf["site"])}</title>
<meta name="description" content="{e(wt["intro"])}">
<link rel="stylesheet" href="player.css">
<script>if (new URLSearchParams(location.search).has("embed") && window.parent !== window) document.documentElement.classList.add("wt-embed");</script>
</head>
<body>
<header class="wt-head"><a href="../">{e(conf["site"])}</a> › <a href="{anchor}">Step {n}</a></header>
<main class="wt-main">
<h1>{e(title)}</h1>
<p class="wt-intro">{e(wt["intro"])} <a href="{anchor}">Open step {n}</a> to follow along.</p>
<div class="wt-player" data-src="{e(wt["id"])}"></div>
<noscript><p>The walkthrough needs JavaScript. The steps are on the <a href="{anchor}">Liferay Upgrade Program page</a>.</p></noscript>
<h2>Transcript</h2>
<ol class="wt-transcript">{items}</ol>
</main>
<script type="application/json" id="wt-data">{js}</script>
<script src="player.js"></script>
</body>
</html>
"""


def main():
	conf = json.loads((HERE / "walkthroughs.json").read_text())
	voice, speed = conf["voice"], conf["speed"]
	index = json.loads(INDEX.read_text()) if INDEX.exists() else {}
	used = {}

	for wt in conf["walkthroughs"]:
		for s in wt["scenes"]:
			cid = clip_id(voice, speed, s["say"])
			used[cid] = s["say"]

	todo = {cid: say for cid, say in used.items() if cid not in index or not (AUDIO / f"{cid}.mp3").exists()}
	index.update(make_audio(voice, speed, todo))
	index = {cid: index[cid] for cid in sorted(used)}

	for mp3 in AUDIO.glob("*.mp3"):
		if mp3.stem not in used:
			mp3.unlink()
			print("removed:", mp3.relative_to(ROOT))

	INDEX.write_text(json.dumps(index, indent=1, sort_keys=True) + "\n")

	for wt in conf["walkthroughs"]:
		scenes = []
		n = wt["step"]
		anchor = f"../#step{n}"

		for s in wt["scenes"]:
			cid = clip_id(voice, speed, s["say"])
			visual = dict(s["visual"])

			if "img" in visual:
				visual["img"] = [[webp(name), at] for name, at in visual["img"]]

			scenes.append({
				"id": s["id"], "chip": s["chip"], "title": s["title"], "href": anchor,
				"say": s["say"], "cap": s["cap"], "audio": f"audio/{cid}.mp3", "dur": index[cid],
				"visual": visual, "side": s.get("side", [])})

		data = {
			"title": wt["title"], "intro": wt["intro"], "workbook": anchor, "lang": "en",
			"strings": {"inWorkbook": f"Open step {n}", "openStep": f"Open step {n} on the {conf['site']} page"}, "hideLinkEmbedded": True,
			"chapters": wt["chapters"], "scenes": scenes}
		out = OUT / f"{wt['id']}.html"

		out.write_text(page(conf, wt, data))
		total = sum(s["dur"] for s in scenes)
		print(f"page: {out.relative_to(ROOT)} ({len(scenes)} scenes, {total:.0f} s of narration)")


if __name__ == "__main__":
	main()
