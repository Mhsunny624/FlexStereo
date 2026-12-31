import subprocess,re,time,os,socket,struct,threading,sys,math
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
            b=list(map(int,re.findall(r'\d+',re.search(r'bounds="([^"]*)"',n)[1])))
            if b[2]>b[0] and b[3]>b[1]: return b
def tap(t,exact=True):
    b=find(t,exact)
    if not b: fails.append('missing '+t); print('MISSING',t); return
    sh('input','tap',str((b[0]+b[2])//2),str((b[1]+b[3])//2)); time.sleep(1.2)
def see(t,exact=False):
    ok=bool(find(t,exact)); print('SEE',t,ok,flush=True)
    if not ok: fails.append('not seen '+t)
def shot(n): open(f'shots/{n}.png','wb').write(subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout)
u=lambda x: struct.pack('>H',len(x.encode()))+x.encode()
got={'pcm':0,'start':[],'settings':[],'song':[],'art':[],'state':[]}; sock=[]
def peer():
    s=socket.create_connection(('127.0.0.1',45870)); sock.append(s)
    s.sendall(u('FLEXSTEREO1')+u('Test Phone')+bytes([102])); f=s.makefile('rb')
    def beat():
        while True:
            try: s.sendall(b'\0')
            except OSError: return
            time.sleep(1)
    threading.Thread(target=beat,daemon=True).start()
    rd=lambda k: struct.unpack('>'+k,f.read(struct.calcsize('>'+k)))
    st=lambda: f.read(rd('H')[0]).decode()
    try:
        while True:
            t=f.read(1)
            if not t: return
            t=t[0]
            if t==1: rd('iiq'); got['start'].append(st())
            elif t==2: e,n,c=rd('iqi'); f.read(c*4); got['pcm']+=c
            elif t==4: got['settings'].append(rd('ifi'))
            elif t==6: got['song'].append((st(),st()))
            elif t==7: got['art'].append(f.read(rd('i')[0])[:2])
            elif t==8: got['state'].append(rd('?')[0])
            elif t==9: got['bye']=True
            elif t not in (3,5): fails.append('bad message %d'%t); return
    except Exception as e: print('peer',e)
def open_app(): sh('am','start','-n','com.flexstereo.app/.MainActivity'); time.sleep(4)
open_app(); shot('01-start'); tap('Need help connecting?'); shot('01b-help'); tap('Close')
tap('Host'); time.sleep(3); see('Recently added'); shot('02-home-new')
subprocess.run(['adb','forward','tcp:45870','tcp:45870']); threading.Thread(target=peer,daemon=True).start(); time.sleep(3)
tap('Library'); see('Blue Harbour'); shot('03-songs'); tap('Albums'); time.sleep(1); shot('04-albums'); tap('Tidelines'); shot('05-album'); tap('Play these songs'); time.sleep(6); see('Pause'); shot('06-mini')
tap('Open player'); time.sleep(3); see('Add to favourites'); tap('Add to favourites'); see('Remove from favourites'); shot('07-player'); tap('Next'); time.sleep(3); see('Copper Rain'); shot('08-next')
sock[0].sendall(bytes([111])); time.sleep(3); see('Blue Harbour')
sock[0].sendall(bytes([110])); time.sleep(2); see('Play',True); sock[0].sendall(bytes([110])); time.sleep(2); see('Pause')
tap('Play queue'); shot('09-queue'); tap('Close')
b=find('Album art',False)
if b: y=str((b[1]+b[3])//2); sh('input','swipe',str(b[2]-60),y,str(b[0]+60),y,'200'); time.sleep(3); see('Copper Rain')
tap('Speaker',False) if find('No Bluetooth speaker yet') is None else tap('No Bluetooth speaker yet'); time.sleep(1); see('Volume on both'); shot('10-speakers')
tap('Swap left and right'); tap('Set each speaker separately'); see('Second phone',True); shot('11-separate'); tap('Set each speaker separately'); tap('Swap left and right')
tap('Fine-tune the sync'); time.sleep(1); see('Sync clicks'); shot('12-tune'); tap('Sync clicks'); time.sleep(3); see('Stop clicks'); tap('Stop clicks'); sh('input','keyevent','4'); time.sleep(1)
tap('Play'); time.sleep(2)
sh('settings','put','system','accelerometer_rotation','0'); sh('settings','put','system','user_rotation','1'); time.sleep(3); shot('13-land-player'); see('Copper Rain'); sh('settings','put','system','user_rotation','0'); time.sleep(3)
tap('Close player'); sh('input','keyevent','4'); time.sleep(.6); sh('input','keyevent','4'); time.sleep(1.5); see('Your favourites'); see('Recently played'); shot('14-home-used')
sh('settings','put','system','user_rotation','1'); time.sleep(3); shot('15-land-home'); sh('settings','put','system','user_rotation','0'); time.sleep(3)
sh('cmd','statusbar','expand-notifications'); time.sleep(3); shot('16-notification'); sh('cmd','statusbar','collapse'); time.sleep(1)
tap('Search'); sh('input','text','orchid'); time.sleep(2); see('Night Ferry'); shot('17-search'); tap('Song options'); see('Go to artist'); tap('Play next')
print(got['pcm'],got['start'],got['song'],got['art'],got['state'][-4:],got['settings'][-3:])
if got['pcm']<44100*10: fails.append('no audio sent')
if ('Blue Harbour','Mina Vale') not in got['song'] or b'\xff\xd8' not in got['art']: fails.append('song info not sent')
# This phone as the second phone, with a stand-in host
running=lambda: 'StereoService' in sh('dumpsys','activity','services','com.flexstereo.app')
tap('Home'); shot('17b-exit'); tap('Exit'); time.sleep(2)
if running() or not got.get('bye') or find('Good',False): fails.append('exit did not disconnect')
sh('input','keyevent','3'); open_app(); see('Continue as host'); tap('Continue as host') ; time.sleep(3); see('Recently played')
if not running(): fails.append('restart after exit')
sh('input','keyevent','3'); time.sleep(2)
if not running(): fails.append('home button stopped it')
tid=re.findall(r'Task\{\w+ #(\d+)[^\n]*com\.flexstereo',sh('dumpsys','activity','activities')); print('TASK',tid)
sh('am','stack','remove',tid[0]); time.sleep(3); print('AFTER SWIPE',running())
if running(): fails.append('swipe away did not disconnect')
sh('am','force-stop','com.flexstereo.app'); subprocess.run(['adb','forward','--remove-all'])
cmds=[]; bye=[]
def clock():
    s=socket.socket(socket.AF_INET,socket.SOCK_DGRAM); s.bind(('0.0.0.0',45872))
    while True:
        d,a=s.recvfrom(64); s.sendto(d[:8]+struct.pack('>q',time.monotonic_ns()),a)
def host():
    l=socket.socket(); l.setsockopt(socket.SOL_SOCKET,socket.SO_REUSEADDR,1); l.bind(('0.0.0.0',45870)); l.listen()
    while True:
        s,_=l.accept(); threading.Thread(target=serve,args=(s,),daemon=True).start()
def serve(s):
    def read():
        while True:
            d=s.recv(100)
            if not d: return
            cmds.extend(x for x in d if 110<=x<=112)
    threading.Thread(target=read,daemon=True).start()
    try:
        art=open('art.jpg','rb').read()
        s.sendall(b'\x06'+u('Night Ferry')+u('Orchid Static')+b'\x07'+struct.pack('>i',len(art))+art+b'\x08\x01')
        s.sendall(b'\x04'+struct.pack('>ifi',1,0.4,0)+b'\x01'+struct.pack('>iiq',1,44100,time.monotonic_ns()+10**9)+u('Night Ferry'))
        n=0
        while not bye:
            c=4096; pcm=b''.join(struct.pack('>hh',v,v) for v in (int(12000*math.sin(i*.05)) for i in range(n,n+c)))
            s.sendall(b'\x02'+struct.pack('>iqi',1,n,c)+pcm); n+=c; time.sleep(c/44100*.9)
        s.sendall(b'\x09')
    except OSError: pass
for f in (clock,host): threading.Thread(target=f,daemon=True).start()
open_app(); see('Continue as host'); shot('18-start-again'); tap('Need help connecting?')
b=find('Host address',True); sh('input','tap',str((b[0]+b[2])//2),str((b[1]+b[3])//2)); sh('input','text','10.0.2.2'); time.sleep(1); tap('Join address'); time.sleep(8)
see('Playing the right side'); see('Night Ferry'); see('In sync'); shot('19-second'); tap('Next'); time.sleep(1); print('CMDS',cmds)
if 111 not in cmds: fails.append('second phone button')
sh('settings','put','system','user_rotation','1'); time.sleep(3); shot('20-land-second'); sh('settings','put','system','user_rotation','0'); time.sleep(3)
bye.append(1); time.sleep(3); see('The host phone disconnected.'); shot('20b-ended')
# In-app update
sh('am','force-stop','com.flexstereo.app'); sh('appops','set','com.flexstereo.app','REQUEST_INSTALL_PACKAGES','allow')
ver=lambda: int(re.findall(r'versionCode=(\d+)',sh('dumpsys','package','com.flexstereo.app'))[0])
before=ver(); open_app(); time.sleep(2); shot('21-update')
if before<4:
    tap('Update to',False); time.sleep(8)
    if ver()==before: tap('Update'); time.sleep(8)
    if ver()==before: fails.append('update did not install')
print('UPDATE',before,ver())
if 'FATAL' in subprocess.run(['adb','logcat','-d','-s','AndroidRuntime:E'],capture_output=True,text=True).stdout: fails.append('crash')
print('FAILS',fails); open('shots/result.txt','w').write(repr(fails)+'\n'+repr(got)+repr(cmds)); sys.exit(bool(fails))
