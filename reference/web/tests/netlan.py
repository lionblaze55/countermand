# Local network test: the Linux app hosts, a second copy finds it by itself, and a plain browser joins by address.
import subprocess, time, os, json
from playwright.sync_api import sync_playwright
E='/home/claude/game/out/linux/Countermand/countermand'
def app(port, d):
    os.makedirs(d, exist_ok=True)
    return subprocess.Popen(['xvfb-run','-a','-s','-screen 0 1280x800x24',E,'--no-sandbox',f'--remote-debugging-port={port}',f'--user-data-dir={d}','--use-gl=angle','--use-angle=swiftshader','--enable-unsafe-swiftshader'],env={**{k:v for k,v in os.environ.items() if 'proxy' not in k.lower()},'COUNTERMAND_X11':'1'},stdout=subprocess.DEVNULL,stderr=open(d+'/log','w'))
FAST="()=>{const R=__cmd.R;R.frame=()=>{for(const p of Object.values(R.pools))p.n=0;R.flat.n=R.glow.n=R.smoke.n=R.bars.n=0;R.time+=.016}}"
PLAY="""()=>{const G=__cmd,g=G.game; if(!g) return 'lobby'; G.speed=25; if(g.phase==='plan'&&!g.out){ const o=G.ai(g.sim,g.me,'normal',g.mem[g.me]||{}); g.lock(o);} return g.phase+' t'+g.sim.s.turn; }"""
with sync_playwright() as p:
    A=app(9301,'/tmp/eA'); time.sleep(5); B=app(9302,'/tmp/eB'); time.sleep(5)
    a=p.chromium.connect_over_cdp('http://127.0.0.1:9301').contexts[0].pages[0]; b=p.chromium.connect_over_cdp('http://127.0.0.1:9302').contexts[0].pages[0]
    for n,q in (('A',a),('B',b)): q.on('pageerror',lambda e,n=n:print('ERR',n,str(e)[:400]))
    for q in (a,b): q.evaluate(FAST)
    a.evaluate("()=>document.getElementById('m2').click()"); a.evaluate("()=>{document.getElementById('nn').value='Host';document.getElementById('n3').click()}"); time.sleep(3)
    print('host lobby:', a.evaluate("()=>document.querySelector('#dlg').innerText.slice(0,160)"))

    b.evaluate("()=>document.getElementById('m2').click()"); time.sleep(4.5)
    print('found:', b.evaluate("()=>document.getElementById('nl').innerText"))
    b.evaluate("()=>{document.getElementById('nn').value='Finder';document.getElementById('na').value='127.0.0.1';document.getElementById('n4').click()}"); time.sleep(2)
    ch=p.chromium.launch(args=['--use-gl=angle','--use-angle=swiftshader','--enable-unsafe-swiftshader'],proxy=None); c=ch.new_page(viewport={'width':900,'height':500})
    c.on('pageerror',lambda e:print('ERR C',str(e)[:400])); c.goto('http://127.0.0.1:47800/'); time.sleep(3); c.evaluate(FAST); c.evaluate("()=>{document.getElementById('nn').value='Browser';document.getElementById('n4').click()}"); time.sleep(2)
    a.evaluate("()=>document.querySelector('[data-map=keep]').click()"); time.sleep(.5); a.evaluate("()=>document.querySelector('[data-mode=coop]').click()"); time.sleep(1)
    for _ in range(3): time.sleep(1.5)
    print('slots:', a.evaluate("()=>__cmd.lobby.lob.slots.map(s=>[s.kind,s.name,s.team].join(':')).join(' | ')"))
    print('C state:', c.evaluate("()=>__cmd.lobby&&__cmd.lobby.lob?'in lobby '+__cmd.lobby.mySlot():document.getElementById('dlg').innerText.slice(0,120)"))
    P=[('A',a),('B',b),('C',c)]
    for q in (b,c): q.evaluate("()=>document.getElementById('lrd')?.click()")
    time.sleep(1); a.evaluate("()=>document.getElementById('lgo').click()"); time.sleep(3)
    t0=time.time(); H={}; last=''; dropped=False
    while time.time()-t0<170:
        st=[]
        for n,q in P:
            try: st.append(n+':'+q.evaluate(PLAY)); 
            except Exception as e: st.append(n+':gone')
            try:
                h=q.evaluate("()=>{const g=__cmd.game;return g&&g.phase!=='run'&&g.phase!=='over'?[g.sim.s.turn,g.sim.hash()]:null}")
                if h: H.setdefault(h[0],{})[n]=h[1]
            except Exception: pass
        s=' '.join(st)
        if s!=last and time.time()-t0>0: last=s
        T=max(H) if H else 0
        if T>=6 and not dropped: # the browser player vanishes and comes back
            dropped=True; print('dropping C at', s); c.evaluate("()=>{const r=__cmd.game.room; r.closed=true; r.ws.close();}"); time.sleep(2); print('host sees bot cover:', a.evaluate("()=>[...__cmd.game.off].join()")); P=P[:2]
        if dropped and T>=9 and len(P)==2:
            c.goto('http://127.0.0.1:47800/'); time.sleep(3); c.evaluate(FAST); c.evaluate("()=>document.getElementById('n4').click()"); time.sleep(4); P.append(('C',c)); print('C back, off:', a.evaluate("()=>[...__cmd.game.off].join()"), c.evaluate(PLAY))
        if T>=16 or 'over' in s: break
        time.sleep(.25)
    print('last', last); bad=[t for t,h in H.items() if len(set(h.values()))>1]; print('turns compared', {t:len(h) for t,h in H.items()}, 'mismatches', bad)
    ch.close()
    [x.terminate() for x in (A,B)]
