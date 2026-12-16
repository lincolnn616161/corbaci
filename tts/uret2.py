import functools, json, os, time, torch
torch.load = functools.partial(torch.load, map_location='cpu')
import torchaudio as ta
from chatterbox.mtl_tts import ChatterboxMultilingualTTS
torch.set_num_threads(os.cpu_count() or 4)
m = ChatterboxMultilingualTTS.from_pretrained(device='cpu')
lines = [l.strip().split('|', 1) for l in open('tts/metin2.txt', encoding='utf-8') if '|' in l]
ayar = [(0.9, 0.3, 101), (0.9, 0.3, 202), (1.0, 0.3, 303), (0.8, 0.4, 404), (0.9, 0.35, 505), (1.0, 0.4, 606)]
meta = []
for n, t in lines:
    for i, (ex, cfg, seed) in enumerate(ayar):
        torch.manual_seed(seed)
        w = m.generate(t, language_id='tr', exaggeration=ex, cfg_weight=cfg, temperature=0.8)
        f = f'out/d{n}_{i}.wav'; ta.save(f, w, m.sr)
        meta.append(dict(n=n, i=i, ex=ex, cfg=cfg, seed=seed, f=f, sec=round(w.shape[-1] / m.sr, 2), metin=t)); print(meta[-1], flush=True)
json.dump(meta, open('out/meta2.json', 'w'), ensure_ascii=False, indent=1)
