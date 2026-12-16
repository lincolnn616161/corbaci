# Chatterbox Multilingual (MIT) ile duygulu Türkçe seslendirme; her satır için birkaç deneme üretir.
import functools, json, os, time, torch
torch.load = functools.partial(torch.load, map_location='cpu')
import torchaudio as ta
from chatterbox.mtl_tts import ChatterboxMultilingualTTS
torch.set_num_threads(os.cpu_count() or 4)
m = ChatterboxMultilingualTTS.from_pretrained(device='cpu')
lines = [l.strip().split('|', 1) for l in open('tts/metin.txt', encoding='utf-8') if '|' in l]
ayar = [(0.7, 0.3, 11), (0.9, 0.3, 22), (0.9, 0.4, 33), (1.1, 0.3, 44), (0.8, 0.5, 55)]
os.makedirs('out', exist_ok=True); meta = []
for n, t in lines:
    for i, (ex, cfg, seed) in enumerate(ayar):
        torch.manual_seed(seed); t0 = time.time()
        w = m.generate(t, language_id='tr', exaggeration=ex, cfg_weight=cfg, temperature=0.85)
        f = f'out/c{n}_{i}.wav'; ta.save(f, w, m.sr)
        meta.append(dict(n=n, i=i, ex=ex, cfg=cfg, seed=seed, f=f, sec=round(w.shape[-1] / m.sr, 2), took=round(time.time() - t0, 1)))
        print(meta[-1], flush=True)
json.dump(meta, open('out/meta.json', 'w'), ensure_ascii=False, indent=1)
