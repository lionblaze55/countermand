import subprocess, time
from playwright.sync_api import sync_playwright
src=open('netlan.py').read(); exec('\n'.join(l for l in src.split('\n') if l.startswith(('FAST=','PLAY='))))
M=[subprocess.Popen(['mosquitto','-c',f'/tmp/mq{n}.conf'],stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL) for n in (1,2)]; time.sleep(1)
with sync_playwright() as p:
    ch=p.chromium.launch(args=['--use-gl=angle','--use-angle=swiftshader','--enable-unsafe-swiftshader']); P=[]
    for n in 'ABC':
        c=ch.new_context(viewport={'width':900,'height':500}); c.add_init_script("localStorage.setItem('cm_relays','ws://127.0.0.1:9001 ws://127.0.0.1:9002');localStorage.setItem('cm_opt',JSON.stringify({quality:0,name:'P-%s'}))"%n)
        q=c.new_page(); q.on('pageerror',lambda e,n=n:print('ERR',n,str(e)[:300])); q.goto('file:///home/claude/game/dist/index.html'); q.evaluate(FAST); q.evaluate("()=>document.getElementById('m2').click()"); P.append((n,q))
    a,b,c=[q for _,q in P]
    a.evaluate("()=>document.getElementById('n1').click()"); time.sleep(2); code=a.evaluate("()=>__cmd.lobby.room.code"); print('code',code)
    for q in (b,c): q.evaluate("c=>{document.getElementById('nc').value=c.toLowerCase();document.getElementById('n2').click()}",code)
    time.sleep(4); print('slots:', a.evaluate("()=>__cmd.lobby.lob.slots.map(s=>[s.kind,s.name,s.team].join(':')).join(' | ')"))
    a.evaluate("()=>{const l=__cmd.lobby.lob;const s=document.querySelector('[data-kind]');s.value='hard';s.dispatchEvent(new Event('change',{bubbles:true}))}"); time.sleep(1)
    a.evaluate("()=>{__cmd.lobby.lob.map='slag';}")
    for q in (b,c): q.evaluate("()=>document.getElementById('lrd').click()")
    time.sleep(1.5); print(a.evaluate("()=>__cmd.lobby.lob.slots.map(s=>[s.kind,s.name,s.team,s.ready].join(':')).join(' | ')")); a.evaluate("()=>document.getElementById('lgo').click()"); time.sleep(2)
    H={}; t0=time.time(); st=''; killed=lossy=False
    while time.time()-t0<100:
        st=' '.join(n+':'+q.evaluate(PLAY) for n,q in P)
        for n,q in P:
            h=q.evaluate("()=>{const g=__cmd.game;return g&&g.phase!=='run'&&g.phase!=='over'?[g.sim.s.turn,g.sim.hash()]:null}")
            if h: H.setdefault(h[0],{})[n]=h[1]
        T=max(H) if H else 0
        if T>=4 and not killed: killed=True; M[0].kill(); print('killed relay 1 at',st)
        if T>=8 and not lossy: # drop 30% of what B receives, and force B out of step
            lossy=True; b.evaluate("()=>{const r=__cmd.game.room,t=r.take.bind(r);for(const c of r.cl)c.onMsg=d=>{if(Math.random()>.3)t(d)}; __cmd.game.sim.s.players[1].energy+=5;}"); print('B: lossy link and corrupted state at',st)
        if T>=20 or 'over' in st: break
        time.sleep(.15)
    print('last',st,'secs',int(time.time()-t0)); print('compared',{t:len(h) for t,h in H.items()},'mismatches',[t for t,h in H.items() if len(set(h.values()))>1])
    a.evaluate("()=>{const g=__cmd.game; g.say('hello <b>x</b>')}"); time.sleep(1); print('chat:', b.evaluate("()=>document.getElementById('clog').innerHTML"))
    a.evaluate("()=>{document.getElementById('bmenu').click();document.getElementById('p5').click()}"); time.sleep(2); print('host left ->', b.evaluate("()=>document.getElementById('dlg').innerText")); b.evaluate("()=>document.getElementById('c1')?.click()"); time.sleep(1); print('solo:', b.evaluate(PLAY)); ch.close()
for m in M: m.kill()
