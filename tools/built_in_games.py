#!/usr/bin/env python3
"""Adds the games built into PocketPlug's "x in 1" machines to assets/catalogue.dat.

    python3 tools/built_in_games.py [app/src/main/assets/catalogue.dat]

MAME has no software list for them, so tools/mame_catalogue.py leaves them out; it runs this at the end. The lists are in
tools/built_in_games.json ({platform: [titles]}), read off each machine's own menu. Titles in capitals are put in normal case
so they look right and match cover art. A platform that already has a list keeps it.
"""
import gzip
import json
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
SMALL = {'a', 'an', 'and', 'at', 'for', 'in', 'of', 'on', 'or', 'the', 'to', 'vs'}
KEEP = {'II', 'III', 'IV', 'VI', 'VR', 'GP', 'UFO', 'TNT', 'BC', 'ET', 'NS', 'OTM', 'CS', 'FIRE-X', 'TV', 'IQ', 'F1', 'F22', 'ASO', 'UU', 'SARS', 'GT', '2P', '4P'}


def title_case(t):
    if not re.search('[A-Z]', t) or t != t.upper():
        return t
    out = []
    for i, w in enumerate(t.split()):
        lw = w.lower()
        if w in KEEP:
            out.append(w)
        elif i and lw in SMALL:
            out.append(lw)
        else:
            out.append(re.sub(r"(^|[-(/&.])([a-z])", lambda m: m.group(1) + m.group(2).upper(), lw))
    return ' '.join(out)


def merge(result, lists):
    for plat, titles in lists.items():
        if plat in result:
            continue
        seen, rows = set(), []
        for t in titles:
            t = title_case(t.strip())
            if t and t.lower() not in seen:
                seen.add(t.lower())
                rows.append([t, '', '', re.sub(r'[^a-z0-9]+', '-', t.lower()).strip('-'), '', ''])   # the app needs a short name for each
        rows.sort(key=lambda r: r[0].lower())
        result[plat] = {'from': "the machine's own menu", 'games': rows}
    return result


def load_lists():
    return json.load(open(os.path.join(HERE, 'built_in_games.json'), encoding='utf-8'))


def write(path, date, result):
    with gzip.GzipFile(path, 'wb', mtime=0) as f:
        head = {k: {'from': v['from'], 'count': len(v['games'])} for k, v in sorted(result.items())}
        f.write((json.dumps({'mame': date, 'platforms': head}, ensure_ascii=False, separators=(',', ':')) + '\n').encode())
        for k, v in sorted(result.items()):
            f.write((k + '\t' + json.dumps(v['games'], ensure_ascii=False, separators=(',', ':')) + '\n').encode())


def read(path):
    with gzip.open(path, 'rt', encoding='utf-8') as f:
        head = json.loads(f.readline())
        result = {}
        for line in f:
            k, _, games = line.rstrip('\n').partition('\t')
            result[k] = {'from': head['platforms'][k]['from'], 'games': json.loads(games)}
    return head['mame'], result


if __name__ == '__main__':
    dat = sys.argv[1] if len(sys.argv) > 1 else os.path.join(ROOT, 'app/src/main/assets/catalogue.dat')
    date, result = read(dat)
    lists = load_lists()
    for k in [k for k, v in result.items() if v['from'] == "the machine's own menu"]:
        del result[k]
    merge(result, lists)
    write(dat, date, result)
    print(len(result), 'platforms,', sum(len(v['games']) for v in result.values()), 'games;', len(lists), 'machines with built-in games')
