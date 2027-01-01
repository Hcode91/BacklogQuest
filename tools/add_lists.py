#!/usr/bin/env python3
"""Adds or replaces platforms in the catalogue from MAME's software lists, without building all of it again.

    python3 tools/add_lists.py <mame git checkout> app/src/main/assets/catalogue.dat

Only `git show HEAD:hash/...` is used, so a checkout without files will do. The format is mame_catalogue.py's.
"""
import gzip
import json
import subprocess
import sys
import xml.etree.ElementTree as ET

LISTS = {
    'Matra Alice 32': ['alice32'], 'Matra Alice 90': ['alice90', 'alice32'], 'Apple I': ['apple1'], 'Apple IIGS': ['apple2gs_flop_orig', 'apple2gs_flop_clcracked', 'apple2gs_flop_misc'], 'Luxor ABC 80': ['abc80_flop', 'abc80_cass', 'abc80_quik'],
    'Acorn Atom': ['atom_cass', 'atom_flop', 'atom_rom'], 'Camputers Lynx': ['camplynx_cass', 'camplynx_flop'], 'Casio PV-1000': ['pv1000'], 'Philips CD-i': ['cdi'], 'Fairchild Channel F': ['channelf'], 'Bandai RX-78 Gundam': ['rx78_cart', 'rx78_cass'],
    'Intellivision': ['intv', 'intvecs'], 'Epoch Super Cassette Vision': ['scv'], 'Epoch Game Pocket Computer': ['gamepock'], 'Tiger Game.com': ['gamecom'], 'Dragon 32 / 64': ['dragon_cart', 'dragon_cass', 'dragon_flop'],
    'Exidy Sorcerer': ['sorcerer_cart', 'sorcerer_cass'], 'Fujitsu FM-7': ['fm7_disk', 'fm7_cass'], 'Fujitsu FM77AV': ['fm77av'], 'Galaksija': ['galaxy'], 'Jupiter Ace': ['jupace_cass'], 'Mattel Aquarius': ['aquarius_cart', 'aquarius_cass'],
    'Exelvision EXL 100': ['exl100'],
    'Commodore CDTV': ['cdtv'], 'EACA Colour Genie': ['cgenie_cass'], 'Commodore 16': ['plus4_cart', 'plus4_cass', 'plus4_flop'], 'Commodore Plus/4': ['plus4_cart', 'plus4_cass', 'plus4_flop'], 'Commodore PET': ['pet_cass', 'pet_flop'],
    'Compucolor II': ['compclr2_flop'], 'VTech CreatiVision': ['crvision'], 'DAI Personal Computer': ['dai_cass'], 'Enterprise 64 / 128': ['ep64_flop', 'ep64_cart'],
    'Amstrad PCW 8256': ['pcw'], 'Amstrad PCW 9512': ['pcw'], 'Acorn Electron': ['electron_cass', 'electron_flop', 'electron_cart'],
}


def rows(xml):
    r = ET.fromstring(xml)
    out = []
    for s in r.findall('software'):
        sup = s.get('supported', 'yes')
        out.append([(s.findtext('description') or s.get('name')).strip(), (s.findtext('year') or '').strip(), (s.findtext('publisher') or '').strip(),
                    s.get('name'), s.get('cloneof', ''), {'no': 'n', 'partial': 'p'}.get(sup, '')])
    return r.get('description'), out


mame, dat = sys.argv[1], sys.argv[2]
lines = gzip.open(dat, 'rt', encoding='utf-8').read().split('\n')
head = json.loads(lines[0])
body = dict(l.split('\t', 1) for l in lines[1:] if l)
for name, lists in LISTS.items():
    games, seen, texts = [], set(), []
    for l in lists:
        p = subprocess.run(['git', '-C', mame, 'show', 'HEAD:hash/%s.xml' % l], capture_output=True)
        if p.returncode:
            print('no list', l)
            continue
        text, got = rows(p.stdout)
        texts.append('%s (%s)' % (text, l))
        for g in got:
            if g[0] + '|' + g[3] not in seen:
                seen.add(g[0] + '|' + g[3])
                games.append(g)
    games.sort(key=lambda g: g[0].lower())
    head['platforms'][name] = {'from': 'MAME software lists: ' + ', '.join(texts), 'count': len(games)}
    body[name] = json.dumps(games, ensure_ascii=False, separators=(',', ':'))
    print(name, len(games))
head['platforms'] = dict(sorted(head['platforms'].items()))
text = json.dumps(head, ensure_ascii=False, separators=(',', ':')) + '\n' + ''.join('%s\t%s\n' % (k, body[k]) for k in sorted(body))
with open(dat, 'wb') as f, gzip.GzipFile(fileobj=f, mode='wb', compresslevel=9, mtime=0, filename='') as z:
    z.write(text.encode('utf-8'))
