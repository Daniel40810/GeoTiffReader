"""stand.py e02 5 19 40 – malt einzelne Bilder des Films nach e02/stand_ZEIT.jpg"""
import sys,importlib,cv2,time
from schnitt import *
m=importlib.import_module(sys.argv[1]); F=m.F; t0=time.time()
for x in sys.argv[2:]: cv2.imwrite(f'{F.ord}/stand_{float(x):06.2f}.jpg',F.bild(float(x)),[1,90])
print('%.0f ms je Bild'%((time.time()-t0)*1000/len(sys.argv[2:])))
