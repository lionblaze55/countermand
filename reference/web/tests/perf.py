from shot import *
with sync_playwright() as p:
    for q in (0,1,2):
        b, pg = page(p, 844, 390, q=q)
        r=pg.evaluate("""()=>{ const G=__cmd; document.getElementById('m1').click(); const g=G.lobby; g.lob.map='crown'; g.resizeLobby(); g.setMode('teams'); g.lob.slots.forEach(s=>{s.kind='ai';s.diff='hard';s.id='x'}); g.start; document.getElementById('lgo').disabled=false; document.getElementById('lgo').click(); const R=G.R,m=G.game;
          let c=0; while(m.sim.s.turn<22&&m.sim.s.over===null&&c++<200){ if(m.phase!=='run'){m.check(true);continue;} const s=m.sim; while(s.s.tick<s.ticks&&s.s.over===null)s.step(); s.ev=[]; if(s.s.over===null)m.finish(); }
          if(m.phase!=='run')m.check(true); G.R.look(13,13,60);G.R.jump(); for(let i=0;i<4;i++)G.frame(1/60); R.r.info.autoReset=false; R.r.info.reset(); G.frame(1/60); const info={calls:R.r.info.render.calls,tris:R.r.info.render.triangles};
          const real=R.r.render.bind(R.r); if(R.comp)R.comp.render=()=>{}; else R.r.render=()=>{}; let mx=0; const t=performance.now(); for(let i=0;i<240;i++){const a=performance.now();G.frame(1/60);mx=Math.max(mx,performance.now()-a);} return {ents:m.sim.s.ents.length,...info,jsMs:+((performance.now()-t)/240).toFixed(2),worst:+mx.toFixed(1)}; }""")
        print('quality',q,r); b.close()
