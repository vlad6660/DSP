import json, gzip, sys, re
src_db, old_dat, out_dat = sys.argv[1:4]
V={};P={};E=[]
for l in open(src_db, encoding='utf-8'):
    o=json.loads(l); d=o['data']
    if o['type']=='vendor': V[o['id']]=d['name']
    elif o['type']=='product': P[o['id']]=d
    elif o['type']=='eq': E.append(d)
T={'in_ear':'i','over_the_ear':'o','on_ear':'o','earbuds':'e'}
K={'peak_dip':'P','low_shelf':'L','high_shelf':'H'}
def num(x): s=('%.2f'%x).rstrip('0').rstrip('.'); return s if s not in('-0','') else '0'
new={}; skip=0
for d in E:
    p=P.get(d['product_id'])
    if not p: skip+=1; continue
    bands=d['parameters'].get('bands',[])
    if any(b['type'] not in K for b in bands) or not bands: skip+=1; continue
    name=(V.get(p['vendor_id'],'')+' '+p['name']).strip()
    a=d.get('author') or ''; det=(d.get('details') or '').strip()
    if det.startswith('Measured by '): src=det[12:]
    elif a=='oratory1990': src='oratory1990 · '+(det or 'preset')
    else: src=(a.split('/')[0]+' · '+det) if det else a
    if a.startswith('Rtings') and not src.startswith('Rtings'): src='Rtings · '+src
    src=src.replace('|','/').replace('_',' ')
    f=';'.join('%s%s:%s:%s'%(K[b['type']],num(b['frequency']),num(b['gain_db']),num(b.get('q',0.707))) for b in bands)
    key=(name.lower(),src.lower())
    new[key]='%s|%s|%s|%s|%s'%(name.replace('|','/'),src,T.get(p.get('subtype'),'?'),num(d['parameters'].get('gain_db',0)),f)
old=gzip.open(old_dat,'rt',encoding='utf-8').read().splitlines()
def nf(f): return ';'.join(p[0]+':'.join(num(float(x)) for x in p[1:].split(':')) for p in f.split(';') if len(p)>1)
fs={nf(v.split('|')[4]) for v in new.values()}
kept=0
for l in old:
    a=l.split('|'); k=(a[0].lower(),a[1].lower())
    if k not in new and nf(a[4]) not in fs: new[k]=l; kept+=1
best={}
for v in new.values():
    k=nf(v.split('|')[4])
    if k not in best or len(v.split('|')[1])<len(best[k].split('|')[1]): best[k]=v
lines=sorted(best.values(), key=lambda s:s.lower())
with gzip.open(out_dat,'wt',encoding='utf-8',compresslevel=9) as g: g.write('\n'.join(lines)+'\n')
print('opra',len(E),'skip',skip,'old kept',kept,'total',len(lines),'models',len({l.split('|')[0].lower() for l in lines}))
