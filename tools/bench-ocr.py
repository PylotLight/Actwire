#!/usr/bin/env python3
"""Generate synthetic UI and benchmark installed tesseract, not user's screen."""
import os,sys,time,statistics,subprocess,resource
from pathlib import Path
from PIL import Image,ImageDraw,ImageFont
out=Path(sys.argv[1]); out.mkdir(parents=True,exist_ok=True)
modeldir=Path(sys.argv[2])
font='/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf'
bold='/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf'
for dark in [True,False]:
    image=Image.new('RGB',(1080,1920),'#101217' if dark else '#f1f4fb')
    d=ImageDraw.Draw(image);fg='#e7e9f0' if dark else '#12151a';sub='#888f9b' if dark else '#444d5d'
    def label(x,y,t,size,heavy=False,color=fg): d.text((x,y),t,font=ImageFont.truetype(bold if heavy else font,size),fill=color)
    label(42,62,'Library',54,True);label(38,155,'Search music',35,color=sub)
    pairs=[('Moon & Tide','Amber Fox'),('Aurora','The Rivers'),('Aurora','Pine City'),('Playlists','Offline collection'),('Mélodie No. 2','Claire Stone'),('History','Recent songs')]
    for i,(title,artist) in enumerate(pairs):
        y=285+i*210;d.rounded_rectangle((32,y,1048,y+178),radius=24,fill='#262b37' if dark else '#fff')
        d.rounded_rectangle((55,y+25,185,y+153),radius=18,fill=['#4b4672','#69807d','#b56565'][i%3])
        label(220,y+34,title,39,True);label(220,y+96,artist,27,color=sub)
    label(58,1650,'Home     Library     Search      Settings',32);label(38,1810,'Play',37,True)
    path=out/('synthetic-dark.png' if dark else 'synthetic-light.png');image.save(path)
    for psm in [11,6]:
        elapsed=[]
        for _ in range(5):
            start=time.monotonic();p=subprocess.run(['tesseract',str(path),'stdout','--tessdata-dir',str(modeldir),'--psm',str(psm)],env={**os.environ,'OMP_THREAD_LIMIT':'1'},text=True,capture_output=True,check=True);elapsed.append((time.monotonic()-start)*1000)
        print(path.name,psm,round(statistics.median(elapsed)),round(max(elapsed)),repr(p.stdout))
print('Peak child RSS KiB',resource.getrusage(resource.RUSAGE_CHILDREN).ru_maxrss)
