# Whisper ile her denemeyi yazıya döker (doğru okunmuş mu) ve perde değişkenliğini ölçer (ne kadar canlı).
import json, sys, numpy as np, whisper, librosa
MP = sys.argv[1] if len(sys.argv) > 1 else 'out/meta.json'
meta = json.load(open(MP, encoding='utf-8'))
ref = {l.split('|')[0]: l.split('|', 1)[1].strip() for l in open('tts/metin.txt', encoding='utf-8') if '|' in l}
w = whisper.load_model('medium')
for r in meta:
    y, sr = librosa.load(r['f'], sr=16000)
    r['yazi'] = w.transcribe(y.astype(np.float32), language='tr', fp16=False, temperature=0)['text'].strip()
    f0, v, _ = librosa.pyin(y, fmin=70, fmax=500, sr=sr)
    f0 = f0[~np.isnan(f0)]
    if len(f0) > 10:
        st = 12 * np.log2(f0 / np.median(f0)); r['perde_st'] = round(float(np.std(st)), 2); r['perde_aralik'] = round(float(np.percentile(st, 95) - np.percentile(st, 5)), 2)
    r['hedef'] = r.get('metin') or ref.get(r['n']); print(r, flush=True)
json.dump(meta, open(MP, 'w'), ensure_ascii=False, indent=1)
