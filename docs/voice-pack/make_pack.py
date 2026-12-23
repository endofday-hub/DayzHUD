"""DayzHUD voice pack builder: clips.txt -> audio clips -> <name>.zip (clips.tsv + NNN.ogg).

Engines
  supertonic  Supertonic 3 via sherpa-onnx (CPU ok). --model-dir, --sid 0-9
  qwen        Qwen3-TTS Base voice clone (GPU recommended). --ref voice.wav --ref-text "..."
  files       your own recordings: <src>/NNN.wav (NNN = line number in clips.txt, 001 = first line)

Examples
  python make_pack.py --engine supertonic --model-dir sherpa-onnx-supertonic-3-tts-int8-2026-05-11 --sid 0 --name 지수
  python make_pack.py --engine qwen --ref me.wav --ref-text "녹음에서 한 말" --name 내목소리
  python make_pack.py --engine qwen --ref me.wav --ref-text "..." --name 내목소리 --only 12,40   # redo two clips
  python make_pack.py --engine files --src recordings --name 내녹음

Already rendered clips in <name>/raw are reused (resume after a crash); --only re-renders just those lines.
"""
import argparse, os, shutil, zipfile
import numpy as np
import soundfile as sf

HERE = os.path.dirname(os.path.abspath(__file__))
ap = argparse.ArgumentParser()
ap.add_argument("--engine", required=True, choices=["supertonic", "qwen", "files"])
ap.add_argument("--name", required=True, help="pack name = zip name shown in the app")
ap.add_argument("--clips", default=os.path.join(HERE, "clips.txt"))
ap.add_argument("--out", default=".", help="folder for <name>/ and <name>.zip")
ap.add_argument("--only", default="", help="comma separated line numbers to re-render")
ap.add_argument("--model-dir"); ap.add_argument("--sid", type=int, default=0); ap.add_argument("--steps", type=int, default=8)
ap.add_argument("--speed", type=float, default=1.0)
ap.add_argument("--ref"); ap.add_argument("--ref-text"); ap.add_argument("--model", default="Qwen/Qwen3-TTS-12Hz-1.7B-Base")
ap.add_argument("--device", default="cuda:0", help="cuda:0 or cpu")
ap.add_argument("--src", help="folder with NNN.wav for --engine files")
ap.add_argument("--pad", type=float, default=0.04, help="silence kept before/after each clip, seconds")
ap.add_argument("--level", type=float, default=-20.0, help="loudness target, dBFS RMS")
a = ap.parse_args()

clips = [l.strip() for l in open(a.clips, encoding="utf-8") if l.strip()]
work = os.path.join(a.out, a.name); raw = os.path.join(work, "raw"); os.makedirs(raw, exist_ok=True)
only = {int(x) for x in a.only.split(",") if x.strip()}


def make_engine():
    if a.engine == "supertonic":
        import sherpa_onnx
        P = a.model_dir.rstrip("/\\") + "/"
        tts = sherpa_onnx.OfflineTts(sherpa_onnx.OfflineTtsConfig(model=sherpa_onnx.OfflineTtsModelConfig(
            supertonic=sherpa_onnx.OfflineTtsSupertonicModelConfig(
                duration_predictor=P + "duration_predictor.int8.onnx", text_encoder=P + "text_encoder.int8.onnx",
                vector_estimator=P + "vector_estimator.int8.onnx", vocoder=P + "vocoder.int8.onnx",
                tts_json=P + "tts.json", unicode_indexer=P + "unicode_indexer.bin", voice_style=P + "voice.bin"),
            num_threads=os.cpu_count() or 4, provider="cpu")))

        def say(text):
            g = sherpa_onnx.GenerationConfig(); g.sid = a.sid; g.num_steps = a.steps; g.speed = a.speed; g.extra["lang"] = "ko"
            r = tts.generate(text, g)
            return np.array(r.samples, dtype=np.float32), r.sample_rate
        return say
    if a.engine == "qwen":
        import torch
        from qwen_tts import Qwen3TTSModel
        gpu = a.device.startswith("cuda")
        m = Qwen3TTSModel.from_pretrained(a.model, device_map=a.device, dtype=torch.bfloat16 if gpu else torch.float32)
        ref, sr = sf.read(a.ref, dtype="float32", always_2d=True)
        prompt = m.create_voice_clone_prompt(ref_audio=(ref.mean(axis=1), sr), ref_text=a.ref_text)

        def say(text):
            w, sr = m.generate_voice_clone(text=text, language="Korean", voice_clone_prompt=prompt)
            return np.asarray(w[0], dtype=np.float32), sr
        return say

    def say(text):  # files
        raise SystemExit(f"missing recording for: {text}")
    return say


def tidy(x, sr):
    """trim edge silence, keep --pad, match loudness so joined clips sound even"""
    if x.ndim > 1: x = x.mean(axis=1)
    on = np.nonzero(np.abs(x) > max(0.01, np.abs(x).max() * 0.02))[0]
    if len(on): x = x[max(0, on[0] - int(sr * 0.01)):on[-1] + int(sr * 0.01)]
    rms = np.sqrt(np.mean(x ** 2)) or 1.0
    x = x * (10 ** (a.level / 20) / rms)
    x = x / max(1.0, np.abs(x).max() / 0.97)  # no clipping
    pad = np.zeros(int(sr * a.pad), np.float32)
    return np.concatenate([pad, x.astype(np.float32), pad])


say = None
for i, text in enumerate(clips, 1):
    f = os.path.join(raw, f"{i:03d}.wav")
    if a.engine == "files":
        src = os.path.join(a.src, f"{i:03d}.wav")
        if not os.path.exists(src): print(f"  {i:03d} 없음 (앱에서 이 조각이 든 문장은 폰 TTS): {text}"); continue
        shutil.copyfile(src, f)
    elif not os.path.exists(f) or i in only:
        say = say or make_engine()
        x, sr = say(text)
        sf.write(f, x, sr)
        print(f"  {i:03d} {text}", flush=True)

# raw -> ogg + clips.tsv + zip
pack = os.path.join(work, "pack"); shutil.rmtree(pack, ignore_errors=True); os.makedirs(pack)
lines = ["# DayzHUD voice pack: clip<TAB>file"]
for i, text in enumerate(clips, 1):
    f = os.path.join(raw, f"{i:03d}.wav")
    if not os.path.exists(f): continue
    x, sr = sf.read(f, dtype="float32")
    sf.write(os.path.join(pack, f"{i:03d}.ogg"), tidy(x, sr), sr, format="OGG", subtype="VORBIS")
    lines.append(f"{text}\t{i:03d}.ogg")
open(os.path.join(pack, "clips.tsv"), "w", encoding="utf-8", newline="\n").write("\n".join(lines) + "\n")
z = os.path.join(a.out, f"{a.name}.zip")
with zipfile.ZipFile(z, "w", zipfile.ZIP_STORED) as zf:  # ogg is already compressed
    for n in sorted(os.listdir(pack)): zf.write(os.path.join(pack, n), n)

# demo.wav: a few sentences joined the way the app joins them
demo = [["300미터 앞", "좌회전입니다"], ["1.2킬로미터 앞", "오른쪽 출구입니다"],
        ["650미터 앞", "신호 과속 단속카메라,", "제한속도 50킬로미터입니다"], ["잠시 후", "회전교차로에서 3시 방향입니다"],
        ["400미터 앞", "어린이 보호구역입니다"], ["경로를 벗어났습니다. 다시 탐색합니다"]]
idx = {t: i for i, t in enumerate(clips, 1)}
out, dsr = [], None
for parts in demo:
    fs = [os.path.join(pack, f"{idx[p]:03d}.ogg") for p in parts]
    if not all(os.path.exists(f) for f in fs): continue
    for f in fs:
        x, dsr = sf.read(f, dtype="float32"); out.append(x)
    out.append(np.zeros(int(dsr * 0.8), np.float32))
if out: sf.write(os.path.join(a.out, f"{a.name}-demo.wav"), np.concatenate(out), dsr)
print(f"{len(lines) - 1}/{len(clips)} clips -> {z} ({os.path.getsize(z) // 1024} KB)")
