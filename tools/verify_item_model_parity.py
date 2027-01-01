from PIL import Image
from pathlib import Path as P
import numpy as np,json,sys,math
ev=P(sys.argv[1]) if len(sys.argv)>1 else P('.qa/archive/item-model-parity')
def mask(im):
 # Inventory slot is uniform gray. The icon uses alpha only at its transparent edges.
 bg=im[0,0].astype('int16')
 return np.max(np.abs(im.astype('int16')-bg),axis=2)>2
def cmp(a,b):
 ma=mask(a);mb=mask(b)
 best=None
 for dy in range(-1,2):
  for dx in range(-1,2):
   c=np.roll(b,(dy,dx),(0,1));m=np.roll(mb,(dy,dx),(0,1))
   union=(ma|m).sum(); inter=(ma&m).sum()
   near=(np.max(np.abs(a.astype('int16')-c.astype('int16')),axis=2)<=2)&ma
   v={'reference_ink':int(ma.sum()),'bubble_ink':int(mb.sum()),'iou':round(int(inter)/max(1,int(union)),4),'matching_color_fraction':round(int(near.sum())/max(1,int(ma.sum())),4),'dx':dx,'dy':dy}
   if best is None or (v['matching_color_fraction'],v['iou'])>(best['matching_color_fraction'],best['iou']):best=v
 return best
out={}
def get(im,x,y,s):
 n=int(s*16);x=round(x*s);y=round(y*s);return im[y:y+n,x:x+n].copy()
for f in ev.glob('*.json'):
 casebook=json.loads(f.read_text('utf8'))
 if 'cases' not in casebook:continue
 for case,doc in casebook['cases'].items():
  slots={r['id'].split(':')[-1]:r for r in doc['slots']}
  if not slots or 'host' in case.lower():continue
  im=np.asarray(Image.open(ev/(case+'.png')).convert('RGB'))
  s=doc['scale'];neo=case.startswith('neo');rows=doc['rows'] if neo else doc['bubbles']
  y=12;result={}
  for r in rows:
   if not r['id'].startswith('model-'):continue
   item=r['id'][len('model-'):];sl=slots[item]
   rx=sl['x'];ry=sl['y'];a=get(im,rx,ry,s)
   x=r['x'] if neo else math.ceil(im.shape[1]/s)-r['width']-12
   yi=r['y'] if neo else y
   b=get(im,x+r['padding'],yi+r['padding']+max(0,(r['bodyHeight']-r['iconSize'])//2),s)
   y+=r['height']+6
   result[item]=cmp(a,b)
  out[case]=result
(ev/'pixel-evidence.json').write_text(json.dumps(out,indent=2))
for case,v in out.items():print(case, ' '.join(k+'='+str(r['matching_color_fraction']) for k,r in v.items()))
if '--verify' in sys.argv:
    for case in [f'Forge-themed-final-GUI{g}-{t}' for g in (2,3) for t in ('text','no-text')]+[f'neo-themed-final-gui{g}-{t}' for g in (2,3) for t in ('text','no-text')]:
        assert len(out[case]) == 6 and all(x['matching_color_fraction'] >= .99 for x in out[case].values()), (case,out[case])
    print('48 themed item-vs-vanilla framebuffer comparisons pass')
