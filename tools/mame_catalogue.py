#!/usr/bin/env python3
"""Builds BacklogQuest's "All games" lists from a MAME source checkout.

    python3 tools/mame_catalogue.py <mame checkout> app/src/main/java/com/backlogquest/app/data/Platforms.kt \
        app/src/main/assets/catalogue.dat

Where the games come from:
- Arcade boards (Sega NAOMI, NAOMI 2, Atomiswave, System SP, Neo Geo and the whole arcade): MAME's
  drivers, as games under each board's BIOS set.
- Consoles, computers and PocketPlug machines with cartridges, discs or tapes: MAME's software
  lists (hash/*.xml). For a PocketPlug machine the lists are the ones its MAME driver uses.
- A PocketPlug machine with no software list has its games built in: it gets none here.

Output, gzipped text (named .dat: the Android build unpacks assets ending in .gz): a first line of JSON {"mame": date, "platforms": {name: {"from": text,
"count": n}}}, then one line per platform: its name, a tab, and a JSON array of games, each
[title, year, maker, set, parent, flags]. flags: "n" not working, "p" partly working. One line
per platform lets the app read just the platform it shows.
"""
import gzip
import json
import os
import re
import subprocess
import sys
import xml.etree.ElementTree as ET
from collections import defaultdict

mame, platforms_kt, out = sys.argv[1], sys.argv[2], sys.argv[3]
SRC = os.path.join(mame, 'src', 'mame')
HASH = os.path.join(mame, 'hash')

# ---------- drivers ----------

MACRO = re.compile(r'^\s*(?:/\*.*?\*/\s*)?(GAME|GAMEL|CONS|COMP|SYST)\s*\(', re.M)


def split_args(s):
    """The arguments of a macro call starting after its '(' (quotes and nesting respected)."""
    args, cur, depth, q, i = [], [], 0, False, 0
    while i < len(s):
        c = s[i]
        if q:
            cur.append(c)
            if c == '\\':
                cur.append(s[i + 1]); i += 1
            elif c == '"':
                q = False
        elif c == '"':
            q = True; cur.append(c)
        elif c == '(':
            depth += 1; cur.append(c)
        elif c == ')':
            if depth == 0:
                args.append(''.join(cur).strip()); return args
            depth -= 1; cur.append(c)
        elif c == ',' and depth == 0:
            args.append(''.join(cur).strip()); cur = []
        else:
            cur.append(c)
        i += 1
    return None


def unquote(s):
    s = s.strip()
    if s.startswith('"') and s.endswith('"'):
        return bytes(s[1:-1], 'utf-8').decode('unicode_escape').encode('latin-1').decode('utf-8', 'replace')
    return s


drivers = {}          # set -> dict
files = {}            # source path -> text
for root, _, names in os.walk(SRC):
    for n in names:
        if not n.endswith('.cpp'):
            continue
        p = os.path.join(root, n)
        try:
            t = open(p, encoding='utf-8', errors='replace').read()
        except OSError:
            continue
        files[p] = t
        for m in MACRO.finditer(t):
            a = split_args(t[m.end():m.end() + 2000])
            if not a:
                continue
            kind = m.group(1)
            try:
                if kind in ('GAME', 'GAMEL'):
                    year, name, parent, machine = a[0], a[1], a[2], a[3]
                    company, full, flags = a[8], a[9], a[10]
                else:
                    year, name, parent, machine = a[0], a[1], a[2], a[4]
                    company, full, flags = a[8], a[9], a[10]
            except IndexError:
                continue
            if not re.fullmatch(r'\w+', name):
                continue
            drivers[name] = dict(kind=kind, year=unquote(year), parent='' if parent == '0' else parent,
                                 machine=machine, maker=unquote(company), title=unquote(full),
                                 flags=flags, file=p)


def root_of(name):
    seen = set()
    while name in drivers and drivers[name]['parent'] and name not in seen:
        seen.add(name)
        name = drivers[name]['parent']
    return name


def driver_flags(d):
    f = d['flags']
    return 'n' if 'NOT_WORKING' in f else ''


def arcade_rows(keep):
    rows = []
    for n, d in drivers.items():
        if 'BIOS_ROOT' in d['flags'] or not keep(n, d):
            continue
        parent = d['parent'] if d['parent'] in drivers and 'BIOS_ROOT' not in drivers[d['parent']]['flags'] else ''
        rows.append([d['title'], d['year'], d['maker'], n, parent, driver_flags(d)])
    return rows


def under(roots):
    return lambda n, d: root_of(n) in roots


def machine_of(n):
    return drivers[n]['machine'] if n in drivers else ''


NAOMI_ROOTS = {'naomi', 'hod2bios', 'f355dlx', 'f355bios', 'airlbios', 'naomigd'}
NAOMI_FILE = lambda d: d['file'].endswith(os.sep + 'naomi.cpp')

arcade = {
    'Sega NAOMI': ('MAME drivers (naomi.cpp)', lambda n, d: NAOMI_FILE(d) and root_of(n) in NAOMI_ROOTS and not d['machine'].startswith('naomi2')),
    'Sega NAOMI 2': ('MAME drivers (naomi.cpp)', lambda n, d: NAOMI_FILE(d) and (root_of(n) == 'naomi2' or d['machine'].startswith('naomi2'))),
    'Atomiswave': ('MAME drivers (dc_atomiswave.cpp)', under({'awbios'})),
    'Sega System SP': ('MAME drivers (segasp.cpp)', under({'segasp'})),
    'Neo Geo': ('MAME drivers (neogeo.cpp)', under({'neogeo'})),
    'Arcade (MAME / FinalBurn Neo)': ('MAME arcade drivers', lambda n, d: d['kind'] in ('GAME', 'GAMEL')),
}

# ---------- software lists ----------

softlists = {}


def softlist(name):
    if name in softlists:
        return softlists[name]
    p = os.path.join(HASH, name + '.xml')
    rows, desc = [], name
    if os.path.exists(p):
        try:
            r = ET.parse(p).getroot()
            desc = r.get('description', name)
            for s in r.findall('software'):
                sup = s.get('supported', 'yes')
                rows.append([
                    (s.findtext('description') or s.get('name')).strip(),
                    (s.findtext('year') or '').strip(),
                    (s.findtext('publisher') or '').strip(),
                    s.get('name'), s.get('cloneof', ''),
                    'n' if sup == 'no' else 'p' if sup == 'partial' else '',
                ])
        except ET.ParseError as e:
            print('skip', name, e, file=sys.stderr)
    softlists[name] = (desc, rows)
    return softlists[name]


# The big platforms, by hand: MAME's lists for each.
MANUAL = {
    'NES': ['nes'], 'Famicom Disk System': ['famicom_flop'], 'SNES': ['snes'], 'Nintendo 64': ['n64'],
    'Game Boy': ['gameboy'], 'Game Boy Color': ['gbcolor'], 'Game Boy Advance': ['gba'],
    'Virtual Boy': ['vboy'], 'Pokémon Mini': ['pokemini'],
    'SG-1000': ['sg1000'], 'Master System': ['sms'], 'Game Gear': ['gamegear'],
    'Mega Drive / Genesis': ['megadriv', 'genesis'], 'Mega-CD': ['segacd', 'megacd', 'megacdj'],
    '32X': ['32x'], 'Saturn': ['saturn'], 'Dreamcast': ['dc'],
    'Atari 2600': ['a2600'], 'Atari 5200': ['a5200'], 'Atari 7800': ['a7800'], 'Atari Lynx': ['lynx'],
    'Atari Jaguar': ['jaguar', 'jaguarcd'],
    'PC Engine / TurboGrafx-16': ['pce', 'tg16'], 'PC Engine CD': ['pcecd'], 'SuperGrafx': ['sgx'],
    'PC-FX': ['pcfx'], 'Neo Geo Pocket': ['ngp'], 'Neo Geo Pocket Color': ['ngpc'], '3DO': ['3do_m2', '3do'],
    'ColecoVision': ['coleco'], 'Intellivision': ['intv'], 'Vectrex': ['vectrex'],
    'WonderSwan': ['wswan'], 'WonderSwan Color': ['wscolor'], 'Watara Supervision': ['svision'],
    'Emerson Arcadia 2001': ['arcadia'], 'Interton VC 4000': ['vc4000'], 'Elektor TV Games Computer': ['elektor'],
    'Amiga CD32': ['cd32'], 'Commodore CDTV': ['cdtv'],
    'Commodore 64': ['c64_cart', 'c64_flop', 'c64_cass'], 'Commodore VIC-20': ['vic1001_cart', 'vic1001_flop', 'vic1001_cass'],
    'Commodore 128': ['c128_cart', 'c128_flop'], 'ZX Spectrum': ['spectrum_cass', 'spectrum_cart'],
    'Amstrad CPC': ['cpc_cass', 'cpc_flop'], 'MSX': ['msx1_cart', 'msx2_cart', 'msx1_flop', 'msx2_flop', 'msx1_cass'],
    'Atari ST': ['st_flop', 'st_cart'], 'Apple II': ['apple2_flop_orig', 'apple2_flop_clcracked', 'apple2_cass'],
    'Commodore Amiga': ['amiga_flop'], 'PlayStation': ['psx'],
    'Mattel HyperScan': ['hyperscan'], 'Bandai Playdia': ['playdia'], 'ZAPiT Game Wave': ['gamewave'],
    'Sega Advanced Pico Beena': ['sega_beena_cart'],
}

# ---------- PocketPlug machines: the lists their drivers use ----------

FUNC = re.compile(r'void\s+(\w+)::(\w+)\s*\(\s*machine_config\s*&\s*config\s*\)\s*\{')
LIST = re.compile(r'SOFTWARE_LIST\s*\(\s*config\s*,\s*"[^"]*"\s*\)\s*\.\s*set_(original|compatible)\s*\(\s*"(\w+)"')


def bodies(text):
    out = {}
    for m in FUNC.finditer(text):
        i, depth = m.end(), 1
        while i < len(text) and depth:
            depth += {'{': 1, '}': -1}.get(text[i], 0)
            i += 1
        out.setdefault(m.group(2), []).append(text[m.end():i])
    return out


def lists_for_set(name):
    d = drivers.get(name)
    if not d:
        return []
    funcs = bodies(files[d['file']])
    found, seen, todo = [], set(), [d['machine']]
    while todo:
        f = todo.pop()
        if f in seen:
            continue
        seen.add(f)
        for b in funcs.get(f, []):
            for kind, lst in LIST.findall(b):
                if kind == 'original' and lst not in found:
                    found.append(lst)
            todo += [c for c in re.findall(r'\b(\w+)\s*\(\s*config\s*\)', b) if c in funcs]
    return found


pp_text = open(platforms_kt, encoding='utf-8').read()
block = pp_text[pp_text.index('val pocketPlugSets'):]
block = block[:block.index('\n    )')]
pocketplug = re.findall(r'"((?:[^"\\]|\\.)*)"\s+to\s+"(\w+)"', block)

# ---------- put it together ----------

result = {}
for plat, (src, keep) in arcade.items():
    rows = arcade_rows(keep)
    if rows:
        result[plat] = {'from': src, 'games': rows}


def from_lists(names):
    rows, used = [], []
    for n in names:
        desc, r = softlist(n)
        if r:
            rows += r; used.append(f'{desc} ({n})')
    return rows, used


for plat, names in MANUAL.items():
    rows, used = from_lists(names)
    if rows:
        result[plat] = {'from': 'MAME software lists: ' + ', '.join(used), 'games': rows}

for plat, set_name in pocketplug:
    plat = plat.replace('\\"', '"')
    if plat in result:
        continue
    rows, used = from_lists(lists_for_set(set_name))
    if rows:
        result[plat] = {'from': 'MAME software lists: ' + ', '.join(used), 'games': rows}

# Same title twice in one platform (several lists): keep the first.
for v in result.values():
    seen, keep = set(), []
    for r in v['games']:
        k = (r[0].lower(), r[3])
        if k not in seen:
            seen.add(k); keep.append(r)
    keep.sort(key=lambda r: r[0].lower())
    v['games'] = keep

try:
    date = subprocess.run(['git', '-C', mame, 'log', '-1', '--format=%cs'], capture_output=True, text=True).stdout.strip()
except OSError:
    date = ''
os.makedirs(os.path.dirname(out), exist_ok=True)
with gzip.open(out, 'wt', encoding='utf-8') as f:
    head = {k: {'from': v['from'], 'count': len(v['games'])} for k, v in sorted(result.items())}
    f.write(json.dumps({'mame': date, 'platforms': head}, ensure_ascii=False, separators=(',', ':')) + '\n')
    for k, v in sorted(result.items()):
        f.write(k + '\t' + json.dumps(v['games'], ensure_ascii=False, separators=(',', ':')) + '\n')
for k in sorted(result):
    print(f'{len(result[k]["games"]):6d}  {k}')
print(len(result), 'platforms,', sum(len(v['games']) for v in result.values()), 'games,', os.path.getsize(out), 'bytes')
