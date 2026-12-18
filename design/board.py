"""Build the editable layout references with the shared OpenPencil CLI."""
import json, math, subprocess
from pathlib import Path
out=Path(__file__).parent
ink='#111315'
panel='#1c1f22'
tile='#292d31'
accent='#ffaf72'
paper='#f6f2ea'
gray='#aeb4b9'
frames=[]
nodes=[]
def node(kind,name,x,y,w,h,fill,**opts):
 nodes.append(dict(type=kind,id='n'+str(len(frames))+'x'+str(len(nodes)),name=name,x=x,y=y,width=w,height=h,fill=fill,**opts))
def box(label,x,y,w,h,fill=tile,r=12):
 node('rectangle',label,x,y,w,h,fill,cornerRadius=r)
def text(label,x,y,w,size=14,color=paper,align='left',weight=500):
 node('text',label,x,y,w,math.ceil(size*1.35),color,content=label,fontFamily='Inter',fontSize=size,fontWeight=str(weight),textGrowth='fixed-width',textAlign=align)
def btn(label,x,y,w,fill=tile):
 box(label+' surface',x,y,w,42,fill);text(label,x,y+12,w,14,ink if fill==accent else paper,'center',600)
def screen(title,active):
 global nodes
 nodes=[]
 frames.append(dict(type='frame',id='art'+str(len(frames)),name=title,x=len(frames)*424,y=0,width=388,height=760,fill=ink,layout='none',children=nodes))
 box('Navigation',0,700,388,60,panel,0)
 for i,label in enumerate(['Tempo','Tune','Tracks','Songs','More']):
  if active==i:box('Selected tool',i*77+4,707,72,46,'#392f28')
  text(label,77*i+2,722,76,13,accent if active==i else gray,'center')
screen('Tempo',0)
text('METRONOME',20,29,170,12,gray);text('Song tempos   ›',220,27,145,14,accent,'right')
for i in range(81):
 a=math.radians(145+i*250/80)
 x=194+116*math.cos(a);y=199+116*math.sin(a)
 r=4 if i%5==0 else 2
 node('ellipse','Pulse',round(x-r/2),round(y-r/2),r,r,accent if i<=28 else gray)
text('B P M',0,145,388,12,gray,'center')
text('112',0,155,388,70,paper,'center',700)
text('Moderato',0,238,388,15,gray,'center')
for i in range(4):node('ellipse','Beat',146+30*i,272,8,8,accent if i==0 else gray)
for x,w,l in [(20,93,'− 1'),(118,152,'Tap tempo'),(275,93,'+ 1')]:btn(l,x,318,w)
btn('Start',20,371,348,accent)
btn('4 beats',20,437,171);btn('Divide ×1',197,437,171)
for i in range(4):btn(str(i+1),20+i*88,488,83,accent if i%2==0 else panel)
text('CLICK SOUND',20,569,125,12,gray);btn('Piano',172,555,196,panel)
text('Volume',20,622,90,14,gray);box('Volume',92,630,208,3,accent,1);text('75%',307,622,58,14,gray,'right')
screen('Mixer',2)
for i,l in enumerate(['Mix 1','+ Take','Export']):btn(l,18+i*119,20,113)
box('Transport',18,78,352,165,panel,16);btn('Pause',28,88,107,accent);btn('Stop',141,88,115)
text('Repeat',270,101,80);text('Headphone click · 112 BPM',30,152,230,13,gray);btn('Mic · Auto',239,140,118)
text('00:04.2',30,201,88,15,gray);text('Moonlight',137,202,98,14,accent);btn('Mix notes',240,190,115)
for j in range(3):
 y=254+j*147
 box('Layer '+str(j+1),18,y,352,139,panel,16)
 text('Layer '+str(j+1)+'   ·   8.6 s',30,y+14,142,15)
 for i,k in enumerate(['Notes','Mute','−']):btn(k,180+i*61,y+3,56)
 btn('Sync',27,y+48,55)
 for i in range(47):
  h=4+round(abs(26*math.sin((j+2)*i*.12)*math.cos(i*.8)))
  box('Waveform',90+i*4,y+69-h/2,2,h,accent if i<23 else gray,1)
 text(['0 ms','30 ms','−20 ms'][j],282,y+59,74,13,accent,'center')
 for i,k in enumerate(['Vol','Pan']):
  x=30+i*165;text(k,x,y+106,40,12,gray);box(k,x+34,y+112,74,3,accent,1);text(['80%','R 30%'][i],x+110,y+105,48,12,paper,'center')
screen('Songs',3)
for i,k in enumerate(['My songs','Notes','Lyrics','Fretbook']):text(k,i*97,28,97,14,accent if i==0 else gray,'center')
text('My songs',20,86,215,27,paper,'left',700);btn('+ Song',280,80,87,accent)
box('Search',18,138,352,49,panel);text('Find a song',31,152,250,16,gray)
for i,k in enumerate(['Last train home','Moonlight','Sunday morning','Waterline']):
 y=201+89*i;box('Song row',18,y,352,80,panel,15);box('Sleeve',30,y+14,52,52,accent if i%2 else '#e6c6a1',9)
 if i==1:
  node('ellipse','Record',37,y+21,39,39,ink);node('ellipse','Label',51,y+35,11,11,accent)
 elif i==0:
  for n in range(5):box('Strings',39+n*8,y+22,4,36,ink,1)
 elif i==2:
  node('ellipse','Sun',42,y+23,28,28,ink);box('Sky',36,y+39,38,19,accent,0)
  for n in range(4):box('Light',38+3*n,y+41+n*5,36-6*n,2,ink,1)
 else:
  for n in range(5):box('Ripples',39,y+23+n*8,34,3,ink,1)
 text(k,98,y+18,244,18,paper,'left',600);text(['1 note   ·   0 mixes','3 notes   ·   1 mix','1 note   ·   0 mixes','0 notes   ·   0 mixes'][i],98,y+44,225,14,gray)
 text('›',337,y+24,22,22,gray)
pen=out/'Studio.pen'
pen.write_text(json.dumps(dict(version='2.8',children=frames)),encoding='utf8')
subprocess.run(['J:/Tools/OpenPencil/openpencil.cmd','convert',str(pen),'-o',str(out/'Studio.fig')],check=True)
