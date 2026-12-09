"""Reads narration with Kokoro (https://huggingface.co/hexgrad/Kokoro-82M), locally.

Run by build.py with the Python that has Kokoro installed (KOKORO_PYTHON):
it reads a JSON object {"voice", "speed", "clips": [[text, wav_path], ...]}
on stdin and writes one 24 kHz WAV file per clip.

Set up once (Kokoro needs Python 3.10 to 3.12):
  python3.12 -m venv ~/kokoro-venv
  ~/kokoro-venv/bin/pip install kokoro soundfile
  (espeak-ng is used for words Kokoro does not know)
"""
import json
import sys

import numpy as np
import soundfile as sf
from kokoro import KPipeline

job = json.load(sys.stdin)
pipeline = KPipeline(lang_code="a", repo_id="hexgrad/Kokoro-82M")

for text, path in job["clips"]:
	audio = np.concatenate([a for _, _, a in pipeline(text, voice=job["voice"], speed=job["speed"])])
	sf.write(path, audio, 24000)
	print("tts:", path, file=sys.stderr)
