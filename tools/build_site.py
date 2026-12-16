#!/usr/bin/env python3
"""src/corbaci.html dosyasından sitenin index.html sayfasını üretir.
Kullanım: python3 tools/build_site.py   (deponun kök klasöründe)"""
import json, pathlib, re, urllib.parse
root = pathlib.Path(__file__).resolve().parent.parent
icon = (root / 'tools' / 'icon.svg').read_text(encoding='utf-8').strip()
head = ('<!doctype html><html lang="tr"><head><meta charset="utf-8">'
        '<meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover">'
        '<meta name="theme-color" content="#0d0e10"><meta name="mobile-web-app-capable" content="yes">'
        '<meta name="apple-mobile-web-app-capable" content="yes"><meta name="apple-mobile-web-app-status-bar-style" content="black-translucent">'
        '<meta name="apple-mobile-web-app-title" content="Çorbacı">'
        '<link rel="icon" type="image/svg+xml" href="data:image/svg+xml,' + urllib.parse.quote(icon) + '">'
        '<style>:root{color-scheme:dark}html,body{margin:0;background:#0d0e10}[hidden]{display:none!important}</style></head><body>')
game = (root / 'src' / 'corbaci.html').read_text(encoding='utf-8')
(root / 'index.html').write_text(head + game + '</body></html>', encoding='utf-8')
ver = re.search(r"const APP_VERSION='(\d+\.\d+\.\d+)'", game).group(1)
# Açık kalmış eski sayfalar bu dosyaya bakıp yeni sürüm çıkınca kendini yeniler.
(root / 'version.json').write_text(json.dumps({'v': ver}) + '\n', encoding='utf-8')
print('index.html', len(head + game), 'bayt · sürüm', ver)
