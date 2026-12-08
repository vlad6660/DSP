import os, re, gzip, sys, json
root = sys.argv[1]; out = sys.argv[2]
rx = re.compile(r'Filter\s*\d*:\s*ON\s+(PK|PEQ|LSC|LS|HSC|HS)\s+Fc\s+([0-9.]+)\s*Hz\s+Gain\s+(-?[0-9.]+)\s*dB(?:\s+Q\s+([0-9.]+))?', re.I)
TYPES = {'over-ear': 'o', 'in-ear': 'i', 'earbud': 'e'}
rows = []; skipped = 0
for dp, dn, fn in os.walk(os.path.join(root, 'results')):
    for f in fn:
        if not f.endswith(' ParametricEQ.txt'): continue
        rel = os.path.relpath(dp, os.path.join(root, 'results')).split(os.sep)
        src = rel[0]; typ = next((TYPES[x] for x in rel if x in TYPES), next(('i' if 'in-ear' in x else 'o' if 'over-ear' in x else 'e' if 'earbud' in x else None for x in rel if any(k in x for k in ('in-ear','over-ear','earbud'))), '?'))
        name = f[:-len(' ParametricEQ.txt')]
        # подставка/риг (например «crinacle/GRAS 43AG-7 over-ear») — в источник
        if len(rel) > 3: src = src + ' · ' + rel[1]
        t = open(os.path.join(dp, f), encoding='utf-8', errors='ignore').read().replace(',', '.')
        m = re.search(r'Preamp:\s*(-?[0-9.]+)', t); pre = float(m.group(1)) if m else 0.0
        fl = []
        for mm in rx.finditer(t):
            ty = mm.group(1).upper(); ty = 'L' if ty in ('LSC','LS') else 'H' if ty in ('HSC','HS') else 'P'
            fl.append('%s%g:%g:%g' % (ty, float(mm.group(2)), float(mm.group(3)), float(mm.group(4) or 0.707)))
        if not fl: skipped += 1; continue
        rows.append('%s|%s|%s|%g|%s' % (name.replace('|','/'), src.replace('|','/'), typ, pre, ';'.join(fl)))
rows.sort(key=lambda r: r.lower())
data = '\n'.join(rows).encode('utf-8')
with gzip.open(out, 'wb', 9) as g: g.write(data)
print(len(rows), 'профилей, пропущено', skipped, 'сырой', len(data)//1024, 'КБ, gz', os.path.getsize(out)//1024, 'КБ')
names = set(r.split('|')[0] for r in rows); print('моделей', len(names))
print('\n'.join(rows[:3]))
