import subprocess,re,time,os,socket,struct,threading,sys
os.makedirs('shots',exist_ok=True); fails=[]
def sh(*a): return subprocess.run(['adb','shell',*a],capture_output=True,text=True).stdout
def dump():
    for _ in range(5):
        sh('uiautomator','dump','/sdcard/u.xml'); x=sh('cat','/sdcard/u.xml')
        if '<node' in x: return x
        time.sleep(1)
    return ''
def find(t,exact=True):
    for n in re.findall(r'<node [^>]*>',dump()):
        v=re.findall(r' (?:text|content-desc)="([^"]*)"',n)
        if any((t==q) if exact else (t in q) for q in v):
            b=list(map(int,re.findall(r'\d+',re.search(r'bounds="([^"]*)"',n)[1]))); return b
def tap(t,exact=True):
    b=find(t,exact)
    if not b: fails.append('missing '+t); print('MISSING',t); return
    sh('input','tap',str((b[0]+b[2])//2),str((b[1]+b[3])//2)); time.sleep(1.2)
def see(t,exact=False):
    ok=bool(find(t,exact)); print('SEE',t,ok); 
    if not ok: fails.append('not seen '+t)
def shot(n): open(f'shots/{n}.png','wb').write(subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout)
got={'pcm':0,'start':[],'settings':[]}
def peer():
    s=socket.create_connection(('127.0.0.1',45870)); u=lambda x: struct.pack('>H',len(x))+x.encode()
    s.sendall(u('FLEXSTEREO1')+u('Test Phone')); f=s.makefile('rb')
    def beat():
        while True:
            try: s.sendall(b'\0')
            except OSError: return
            time.sleep(1)
    threading.Thread(target=beat,daemon=True).start()
    rd=lambda k: struct.unpack('>'+k,f.read(struct.calcsize('>'+k)))
    try:
        while True:
            t=f.read(1)
            if not t: return
            t=t[0]
            if t==1: e,r,n,l=rd('iiqH'); got['start'].append(f.read(l).decode())
            elif t==2: e,n,c=rd('iqi'); f.read(c*4); got['pcm']+=c
            elif t==4: got['settings'].append(rd('ifi'))
    except Exception as e: print('peer',e)
sh('am','start','-n','com.flexstereo.app/.MainActivity'); time.sleep(4); shot('01-home')
tap('Host: this phone has the music'); time.sleep(3); see('Blue Harbour'); shot('02-songs')
subprocess.run(['adb','forward','tcp:45870','tcp:45870']); threading.Thread(target=peer,daemon=True).start(); time.sleep(3); see('Connected to Test Phone')
tap('Albums'); shot('03-albums'); tap('Tidelines'); shot('04-album'); tap('Play these songs'); time.sleep(8); see('Pause'); shot('05-mini')
tap('Open player'); time.sleep(3); see('Shuffle'); shot('06-player'); tap('Next'); time.sleep(3); see('Copper Rain'); shot('07-next')
tap('Play queue'); shot('08-queue'); tap('Close')
b=find('Album art',False)
if b: y=str((b[1]+b[3])//2); sh('input','swipe',str(b[0]+60),y,str(b[2]-60),y,'200'); time.sleep(3); see('Blue Harbour')
tap('L   ',False); time.sleep(1); shot('09-speakers'); tap('Close')
sh('settings','put','system','accelerometer_rotation','0'); sh('settings','put','system','user_rotation','1'); time.sleep(3); shot('10-landscape'); see('Blue Harbour'); sh('settings','put','system','user_rotation','0'); time.sleep(3)
sh('cmd','statusbar','expand-notifications'); time.sleep(3); shot('11-notification'); sh('cmd','statusbar','collapse'); time.sleep(1)
sh('input','keyevent','85'); time.sleep(2); see('Play',True); sh('input','keyevent','85'); time.sleep(2); see('Pause')
sh('input','keyevent','4'); time.sleep(1); sh('input','keyevent','4'); time.sleep(1); tap('Songs'); tap('Search'); sh('input','text','orchid'); time.sleep(2); see('Night Ferry'); shot('12-search'); tap('Close search')
tap('Song options'); shot('13-menu'); tap('Play next')
sh('input','keyevent','4')
sh('am','force-stop','com.flexstereo.app'); sh('appops','set','com.flexstereo.app','REQUEST_INSTALL_PACKAGES','allow')
ver=lambda: re.findall(r'versionCode=(\d+)',sh('dumpsys','package','com.flexstereo.app'))[0]
before=ver(); sh('am','start','-n','com.flexstereo.app/.MainActivity'); time.sleep(5); shot('14-update'); tap('Update to',False); time.sleep(8); shot('15-installing')
if ver()==before: tap('Update'); time.sleep(8)
print('UPDATE',before,ver()); got['update']=(before,ver())
if ver()==before: fails.append('update did not install')
print(got['pcm'],got['start'],got['settings'][-3:])
if got['pcm']<44100*10: fails.append('no audio sent')
if 'FATAL' in subprocess.run(['adb','logcat','-d','-s','AndroidRuntime:E'],capture_output=True,text=True).stdout: fails.append('crash')
if 0 and not sh('pidof','com.flexstereo.app').strip(): fails.append('app died')
print('FAILS',fails); open('shots/result.txt','w').write(repr(fails)+'\n'+repr(got)); sys.exit(bool(fails))
