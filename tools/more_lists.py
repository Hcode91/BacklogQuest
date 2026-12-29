#!/usr/bin/env python3
"""Lists for the platforms tools/mame_catalogue.py has nothing for, added to assets/catalogue.dat.

    python3 tools/more_lists.py [catalogue.dat]                       add tools/more_games.json to the catalogue
    python3 tools/more_lists.py --gather <mame> <libretro-database> <ouya-game-data> <scummvm-web>
                                                                      rebuild tools/more_games.json from checkouts of those

Sources, one per platform (kept as each list's "from"):
- MAME software lists the driver scan misses, without the system and office software in the computer ones.
- libretro-database: Elektor, Symbian, DSi, DOS, Doom engine, Quake, RPG Maker, and Java phone games (only those from known game publishers, since the
  full Java list is mostly clocks, tools and repacks).
- ouya-saviors/ouya-game-data, and ScummVM's own list of supported games.
- tools/obscure_games.json: short lists typed in from Wikipedia, MobyGames and VideoGameGeek.
- PocketPlug machines with one built-in game list that game: the machine itself.
"""
import glob
import hashlib
import json
import os
import re
import subprocess
import sys
import unicodedata
import xml.etree.ElementTree as ET

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import built_in_games

JSON = os.path.join(HERE, 'more_games.json')
KT = os.path.join(os.path.dirname(HERE), 'app/src/main/java/com/backlogquest/app/data/Platforms.kt')
ONE_GAME = 'The game built into the machine'

# platform -> MAME lists
LISTS = {
    'NEC PC-9801': ['pc98', 'pc98_cd', 'pc98_flop_orig'], 'NEC PC-9821': ['pc98', 'pc98_cd', 'pc98_flop_orig'],
    'Fujitsu FM TOWNS': ['fmtowns_cd', 'fmtowns_flop_orig', 'fmtowns_flop_misc', 'fmtowns_flop_cracked'],
    'Casio Loopy': ['casloopy'], 'LeapFrog ClickStart': ['clickstart_cart'], 'LeapFrog Didj': ['leapfrog_didj_cart'],
    'VTech V.Smile': ['vsmile_cart'], 'VTech V.Smile Motion': ['vsmilem_cart'], 'VTech V.Smile Baby': ['vsmileb_cart'],
    'M&D Monon Color': ['monon_color'], 'Benesse Challenge Gear': ['challenge_gear_cart'],
    'Takara e-kara': ['ekara_cart'], 'Takara e-kara (Europe, includes 3 songs)': ['ekara_cart'],
    'Takara e-kara Pro Headset (US, includes 3 songs)': ['ekara_cart'],
    'Hitachi Basic Master Level 3': ['bml3_cass', 'bml3_flop'], 'Hitachi Basic Master Level 3 Mark II': ['bml3_cass', 'bml3_flop'],
    'Hitachi Basic Master Level 3 Mark 5': ['bml3_cass', 'bml3_flop'],
}
# Section headings in MAME's files whose software isn't games.
NOT_GAMES = re.compile(r'operating system|programming|construction tools|painting|sound players|office|generic applications|artbooks|'
                       r'coverdisks|incomplete|driver disks|disk copiers|os & system|^system discs', re.I)
HEADING = re.compile(r'^<!-- ?(!.*|.*(?:disks|discs)) *-->$', re.I)
BML3_TOOLS = re.compile(r'HI-Writer|Disk BASIC|FCG6890|Word Processor|^IG Demo', re.I)

# PocketPlug machines that are computers, or hold several games nobody has listed.
NOT_ONE_GAME = {'Hitachi Basic Master Jr.', 'Acorn A7000', 'E-Star Brick Game 96-in-1', 'Frael Bruc 100-1', 'Frael Bruc 100-2',
                'Nintendo DS'}

JAVA_MAKERS = {
    'gameloft': 'Gameloft', 'electronic arts': 'Electronic Arts', 'inlogic': 'Inlogic', 'handy-games': 'HandyGames',
    'mr. goodliving': 'Mr. Goodliving', 'glu mobile': 'Glu Mobile', 'digital chocolate': 'Digital Chocolate', 'thq': 'THQ Wireless',
    'baltoro': 'Baltoro Games', 'i-play': 'I-play', 'disney': 'Disney', 'living mobile': 'Living Mobile', 'namco': 'Namco',
    'player one': 'Player One', 'in-fusio': 'In-Fusio', 'konami': 'Konami', 'lemonquest': 'LemonQuest', 'lemon quest': 'LemonQuest',
    'hands-on mobile': 'Hands-On Mobile', 'sega': 'Sega', 'tequila mobile': 'Tequila Mobile', 'kiloo': 'Kiloo', 'capcom': 'Capcom',
    'mforma': 'Mforma', 'sumea': 'Sumea', 'orange pixel': 'Orange Pixel', 'orangepixel': 'Orange Pixel', 'macrospace': 'Macrospace',
    'jamdat': 'JAMDAT', 'rovio': 'Rovio', 'eidos': 'Eidos', 'ifone': 'iFone', 'taito': 'Taito', 'popcap': 'PopCap', 'fishlabs': 'Fishlabs',
    'square enix': 'Square Enix', 'ubisoft': 'Ubisoft', 'activision': 'Activision', 'com2us': 'Com2uS', 'gamevil': 'Gamevil',
    'hudson': 'Hudson Soft', 'sony pictures': 'Sony Pictures', 'artificial life': 'Artificial Life', 'elkware': 'Elkware',
}


def slug(t):
    a = unicodedata.normalize('NFKD', t).encode('ascii', 'ignore').decode()
    return re.sub(r'[^a-z0-9]+', '-', a.lower()).strip('-') or 'g' + hashlib.sha1(t.encode()).hexdigest()[:8]


def rows_of(items):
    """[title, year, maker] items as catalogue rows, one per title, each with its own short name."""
    seen, used, rows = set(), set(), []
    for it in items:
        t, y, m = (list(it) + ['', ''])[:3] if isinstance(it, (list, tuple)) else (it, '', '')
        t = t.strip()
        if not t or t.lower() in seen:
            continue
        seen.add(t.lower())
        s = b = slug(t); n = 2
        while s in used:
            s = f'{b}-{n}'; n += 1
        used.add(s)
        rows.append([t, str(y), m, s, '', ''])
    return sorted(rows, key=lambda r: r[0].lower())


def mame_list(mame, name):
    p = os.path.join(mame, 'hash', name + '.xml')
    raw = open(p, encoding='utf-8').read()
    skip, bad, english = False, set(), {}
    for line in raw.split('\n'):
        h = HEADING.match(line)
        if h:
            skip = bool(NOT_GAMES.search(h[1].lstrip('!').strip()))
        s = re.search(r'<software name="(\w+)"', line)
        if s:
            if skip:
                bad.add(s[1])
            c = re.search(r'<!-- \d+ - (.*?) -->', line)
            if c and name == 'monon_color':
                english[s[1]] = c[1].replace('! :', '!:')
    root, rows = ET.fromstring(raw), []
    for s in root.findall('software'):
        n = s.get('name')
        title = english.get(n) or (s.findtext('description') or n).strip()
        if n in bad or (name.startswith('bml3') and BML3_TOOLS.search(title)):
            continue
        sup = s.get('supported', 'yes')
        rows.append([title, (s.findtext('year') or '').strip(), (s.findtext('publisher') or '').strip(), n, s.get('cloneof', ''),
                     'n' if sup == 'no' else 'p' if sup == 'partial' else ''])
    return root.get('description', name), rows


def show(repo, path):
    return subprocess.run(['git', '-C', repo, 'show', 'HEAD:' + path], capture_output=True, check=True).stdout.decode('utf-8', 'replace')


def dat_names(text):
    return re.findall(r'^\tname "(.+)"', text[text.index('\ngame ('):], re.M)   # the first name is the list's own


def plain(t):
    t = re.sub(r'(\s*[(\[][^()\[\]]*[)\]])+\s*$', '', t).strip()
    return re.sub(r'^(.*), (The|A)\b( - .*)?$', lambda m: f'{m[2]} {m[1]}{m[3] or ""}', t)


SIDE = re.compile(r'\((?:Beta|Demo|Proto|Sample|Kiosk|Update|DLC|Test|Program|Taikenban|System)|Kiosk|Download Play|Demo\)', re.I)


def usa_first(names):
    """One title per game: the USA name if there is one, then Europe, then the rest."""
    return [plain(n) for n in sorted(names, key=lambda n: (0 if '(USA' in n else 1 if '(Europe' in n or '(World' in n else 2))]


def java_games(text):
    found = {}
    for n in dat_names(text):
        m = re.match(r'(.+?) \(([^()]+)\) \([^()]*\) \(CLDC', n)
        if not m or re.search(r'demo|trial|theme|wallpaper|screensaver|test', m[1], re.I):
            continue
        maker = next((v for k, v in JAVA_MAKERS.items() if k in m[2].lower()), None)
        t = re.sub(r'[™®©]', '', m[1]).replace('_', ' ').strip()
        t = re.sub(r'\s+', ' ', t)
        if not maker or not re.search(r'[A-Za-z]{3}', t) or not re.match(r'[\w\'"(]', t):
            continue
        k = re.sub(r'[^a-z0-9]', '', t.lower())
        e = found.setdefault(k, [0, {}, maker])
        e[0] += 1
        e[1][t] = e[1].get(t, 0) + 1
    # Two or more builds: a real release for several phones, not a one-off repack.
    out = []
    for n, names, maker in found.values():
        if n >= 2:
            best = max(names, key=lambda x: (names[x], not x.isupper(), not x.islower()))
            out.append([built_in_games.title_case(best), '', maker])
    return out


def gather(mame, ldb, ouya, scumm):
    out = {}
    for plat, names in LISTS.items():
        rows, used = [], []
        for n in names:
            desc, r = mame_list(mame, n)
            rows += r; used.append(f'{desc} ({n})')
        seen, keep, titles = set(), [], set()
        for r in rows:
            if r[3] not in seen and r[0].lower() not in titles:
                seen.add(r[3]); titles.add(r[0].lower()); keep.append(r)
        out[plat] = {'from': 'MAME software lists: ' + ', '.join(used), 'games': sorted(keep, key=lambda r: r[0].lower())}
    elek = [plain(n) for n in dat_names(show(ldb, 'metadat/lost-level-archive/Elektor - TV Games Computer.dat'))]
    out['Elektor TV Games Computer'] = {'from': 'libretro-database (Lost Level Archive)', 'games': rows_of([t for t in elek if not re.search('assembler|monitor|test|^editor|^ticker', t, re.I)])}
    out['Symbian phones'] = {'from': 'libretro-database (No-Intro)', 'games': rows_of([plain(n) for n in dat_names(show(ldb, 'metadat/no-intro/Mobile - Symbian.dat'))])}
    out['Java phone games'] = {'from': 'libretro-database, games from known publishers', 'games': rows_of(java_games(show(ldb, 'dat/Mobile - J2ME.dat')))}
    dsi = [n for n in dat_names(show(ldb, 'metadat/no-intro/Nintendo - Nintendo DSi.dat')) if not SIDE.search(n)]
    out['Nintendo DSi'] = {'from': 'libretro-database (No-Intro)', 'games': rows_of(usa_first(dsi))}
    dos, y = [], show(ldb, 'dat/DOS.dat')
    for b in re.split(r'^game \(', y, flags=re.M)[1:]:
        f = lambda k: (re.search(rf'^\t{k} "(.*)"', b, re.M) or ['', ''])[1]
        if re.search(r'[A-Za-z0-9]{2}', f('name')):
            dos.append([plain(f('name')), f('releaseyear'), f('developer')])
    out['DOS PC'] = {'from': 'libretro-database', 'games': rows_of(dos)}
    doom = [n for n in dat_names(show(ldb, 'dat/DOOM.dat')) if not re.search(r'Music|\(Alpha|Test', n)]
    out['Doom engine'] = {'from': 'libretro-database', 'games': rows_of([plain(n) for n in doom])}
    quake = [n for q in ('Quake', 'Quake II', 'Quake III') for n in dat_names(show(ldb, f'dat/{q}.dat'))]
    out['Quake'] = {'from': 'libretro-database', 'games': rows_of([plain(n) for n in quake])}
    out['RPG Maker'] = {'from': 'libretro-database (not complete)', 'games': rows_of([n for n in dat_names(show(ldb, 'dat/RPG Maker.dat')) if 'Test Suite' not in n])}
    items = []
    for f in sorted(glob.glob(os.path.join(ouya, 'classic', '*.json'))):
        g = json.load(open(f, encoding='utf-8'))
        genres = set(g.get('genres') or [])
        if genres and not genres - {'App', 'Entertainment', 'Emulator', 'Video', 'VIP Room', 'Utility', 'Music'} or genres & {'Emulator', 'App', 'Utility', 'Video'}:
            continue
        items.append([re.sub(r'\s+', ' ', g['title']), '', (g.get('developer') or {}).get('name') or ''])
    out['Ouya'] = {'from': 'ouya-saviors/ouya-game-data', 'games': rows_of(items)}
    y = show(scumm, 'data/en/games.yaml')
    val = lambda b, k: ((re.search(rf"^    {k}: (.*)$", b, re.M) or [0, ''])[1]).strip().strip("'\"").replace("''", "'")
    out['ScummVM'] = {'from': "ScummVM's supported games", 'games': rows_of([[val(b, 'name'), val(b, 'year'), ''] for b in re.split(r'^-\n', y, flags=re.M)[1:]])}
    with open(JSON, 'w', encoding='utf-8') as f:
        f.write('{\n' + ',\n'.join(json.dumps(k, ensure_ascii=False) + ': ' + json.dumps(v, ensure_ascii=False, separators=(',', ':')) for k, v in sorted(out.items())) + '\n}\n')


def one_game_machines(result):
    kt = open(KT, encoding='utf-8').read()
    block = lambda start, end: kt[kt.index(start):][:kt[kt.index(start):].index(end)]
    text = lambda s: s.replace('\\"', '"')
    plats = [text(p) for p in re.findall(r'"((?:[^"\\]|\\.)*)"\s+to\s+"\w+"', block('val pocketPlugSets', '\n    )'))]
    none = {text(p) for p in re.findall(r'"((?:[^"\\]|\\.)*)"', block('val withoutGames', '\n    )'))} | NOT_ONE_GAME
    return [p for p in plats if p not in result and p not in none]


def merge(result):
    more = json.load(open(JSON, encoding='utf-8'))
    typed = json.load(open(os.path.join(HERE, 'obscure_games.json'), encoding='utf-8'))
    more.update({k: {'from': v['from'], 'games': rows_of(v['games'])} for k, v in typed.items()})
    for k, v in more.items():
        if k not in result and v['games']:
            result[k] = v
    for p in one_game_machines(result):
        result[p] = {'from': ONE_GAME, 'games': rows_of([p])}
    return more


if __name__ == '__main__':
    if len(sys.argv) > 1 and sys.argv[1] == '--gather':
        gather(*sys.argv[2:6])
        sys.exit()
    dat = sys.argv[1] if len(sys.argv) > 1 else os.path.join(built_in_games.ROOT, 'app/src/main/assets/catalogue.dat')
    date, result = built_in_games.read(dat)
    more = json.load(open(JSON, encoding='utf-8')) | json.load(open(os.path.join(HERE, 'obscure_games.json'), encoding='utf-8'))
    for k in [k for k, v in result.items() if v['from'] == ONE_GAME or (k in more and v['from'] == more[k]['from'])]:
        del result[k]   # replaced below
    merge(result)
    built_in_games.write(dat, date, result)
    print(len(result), 'platforms,', sum(len(v['games']) for v in result.values()), 'games,', os.path.getsize(dat), 'bytes')
