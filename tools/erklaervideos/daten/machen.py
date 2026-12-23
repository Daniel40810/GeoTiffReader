#!/usr/bin/env python3
"""machen.py SPITZBERGEN.tif GLETSCHER.shp ZIEL – schneidet das Höhenmodell in vier Kacheln und malt die Gletscherflächen in
dessen Gitter. Braucht tifffile, imagecodecs, pyshp und opencv.

Höhen: Terrengmodell Svalbard (S0), Umrisse: Glacier Area Outlines - Svalbard 1936-2010 (CryoClim_GAO_SJ_2010), beide
Norwegian Polar Institute, CC BY 4.0, aus https://github.com/GlacioHack/xdem-data"""
import sys,os,tifffile,numpy as np,shapefile,cv2
hoehen,umrisse,ziel=sys.argv[1:4]
f=tifffile.TiffFile(hoehen); p=f.pages[0]; z=p.asarray(); h,w=z.shape; dx,dy=p.tags[33550].value[:2]; x0,y0=p.tags[33922].value[3:5]
lage=[(t,{34735:'H',34736:'d',34737:'s'}[t],p.tags[t].count,p.tags[t].value,True) for t in(34735,34736,34737) if t in p.tags]
def schreibe(name,a,west,nord,**k):
    e=[(33550,'d',3,(dx,dy,0.),True),(33922,'d',6,(0.,0.,0.,west,nord,0.),True)]+lage+k.pop('extra',[])
    tifffile.imwrite(os.path.join(ziel,name),a,tile=(256,256),compression='deflate',metadata=None,extratags=e,**k); print(name,a.shape,os.path.getsize(os.path.join(ziel,name)))
mr,mc=h//2,w//2
for n,r,c,rr,cc in(('NW',0,0,mr,mc),('NO',0,mc,mr,w),('SW',mr,0,h,mc),('SO',mr,mc,h,w)): schreibe(f'Kachel_{n}.tif',z[r:rr,c:cc].astype(np.float32),x0+c*dx,y0-r*dy,photometric='minisblack',predictor=3)
m=np.zeros((h,w),np.uint8)
for s in shapefile.Reader(umrisse,encoding='latin1').iterShapes():
    a,b,c,d=s.bbox
    if c<x0 or a>x0+dx*w or d<y0-dy*h or b>y0: continue
    t=list(s.parts)+[len(s.points)]
    for i in range(len(t)-1):
        q=np.array(s.points[t[i]:t[i+1]]); q=np.stack([(q[:,0]-x0)/dx*16,(y0-q[:,1])/dy*16],1); flaeche=np.sum(q[:-1,0]*q[1:,1]-q[1:,0]*q[:-1,1]) # im Uhrzeigersinn: außen; andersherum: ein Loch
        cv2.fillPoly(m,[np.round(q).astype(np.int32)],1 if flaeche>0 else 0,8,4)
farben=np.zeros((3,256),np.uint16); farben[:,1]=[0x8f*257,0xd8*257,0xf7*257]
schreibe('Gletscher_2010.tif',m,x0,y0,photometric='palette',colormap=farben,extra=[(42113,'s',2,'0',True)])
print('Gletscher: %.1f %% der Fläche, %.0f km2'%(m.mean()*100,m.sum()*dx*dy/1e6))
