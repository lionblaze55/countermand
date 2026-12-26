# Drives the real interface the way a person would: first with a mouse and keyboard, then with fingers on a phone-sized screen.
from shot import *
import json, os, sys, tempfile
fails = []
def ok(n, c, extra=''):
    print(('PASS ' if c else 'FAIL ') + n + ('' if c else '  ' + str(extra)))
    if not c: fails.append(n)
def tools(pg):
    F = lambda n=3, d=1/30: pg.evaluate("([n,d])=>{for(let q=0;q<n;q++)__cmd.frame(d)}", [n, d])
    J = lambda s: pg.evaluate("()=>{const G=__cmd,g=G.game,s=g&&g.sim;return (" + s + ")}")
    def turn(n=1):
        for _ in range(n):
            pg.evaluate("()=>{const G=__cmd,g=G.game;if(g.phase==='plan')G.execute();let c=0;while(g.phase==='run'&&c++<900)G.frame(1/20)}")
    at = lambda x, y: pg.evaluate("([x,y])=>__cmd.hexAt(x,y)", [x, y])
    scr = lambda i: J(f"G.R.screen(s.byId.get({i})).slice(0,2)")
    return F, J, turn, at, scr
def mouse_drag(pg, F, a, b, steps=8):
    pg.mouse.move(*a); pg.mouse.down()
    for k in range(1, steps + 1): pg.mouse.move(a[0] + (b[0] - a[0]) * k / steps, a[1] + (b[1] - a[1]) * k / steps); F(1)
    pg.mouse.up(); F(2)

def mouse_run(p):
    b, pg = page(p, 1280, 720, q=0); F, J, turn, at, scr = tools(pg)
    F(5); pg.click('#m3'); F(5); ok('tutorial opens', 'headquarters' in pg.inner_text('#tut').lower()); pg.click('#t1')
    pg.keyboard.press('KeyZ'); F(2); ok('Z opens build mode', J("G.mode") == 'build' and not pg.is_hidden('#hint'))
    pad = J("G.freePads()[0]"); pg.mouse.click(*at(*pad)); F(2); ok('pad opens the structure list', J("G.menuOf&&G.menuOf.k") == 'pad')
    pg.click('[data-b=factory]'); F(2); ok('factory planned on the pad', J("JSON.stringify(G.draft.builds)") == json.dumps([['factory', *pad]], separators=(',', ':'))); ok('energy shows 200', pg.inner_text('#en') == '200')
    ok('tutorial moved on', 'Execute' in pg.inner_text('#tut'))
    pg.keyboard.press('Backspace'); F(1); ok('undo takes it back', J("G.draft.builds.length") == 0 and pg.inner_text('#en') == '500')
    pg.mouse.click(*at(*pad)); F(1); pg.click('[data-b=factory]'); F(1)
    pg.keyboard.press('Space'); F(2); ok('executing', J("g.phase") == 'run'); turn(); ok('turn 2, factory stands', J("s.s.turn") == 2 and J("s.s.ents.some(e=>e.t==='factory'&&e.o===0)"))
    F(20); f = J("s.s.ents.find(e=>e.t==='factory'&&e.o===0).id"); pg.mouse.click(*scr(f)); F(2); ok('factory opens the vehicle list', J("G.menuOf&&G.menuOf.k") == 'veh')
    pg.click('[data-b=mech]'); F(1); ok('mech refused without a fabricator', not J(f"(G.draft.units[{f}]||{{}}).make"))
    pg.click('[data-b=tank]'); F(1); ok('tank ordered', J(f"G.draft.units[{f}].make") == 'tank' and pg.inner_text('#en') == '200', pg.inner_text('#en'))
    n = J("s.s.nodes.map(n=>[n.x,n.y]).sort((a,b)=>G.hex.dist(...a,2,11)-G.hex.dist(...b,2,11))[0]"); goal = J(f"G.hex.around({n[0]},{n[1]}).filter(q=>s.walk(s.key(...q),false)).sort((a,b)=>G.hex.dist(...a,{pad[0]},{pad[1]})-G.hex.dist(...b,{pad[0]},{pad[1]}))[0]")
    pg.evaluate("([x,y])=>{__cmd.R.look(x,y,44);__cmd.R.jump()}", [(pad[0] + goal[0]) / 2, (pad[1] + goal[1]) / 2]); F(3)
    mouse_drag(pg, F, scr(f), at(*goal)); p1 = J(f"G.draft.units[{f}].p"); ok('dragging from the factory sets its rally path', p1 and p1[-1] == goal, (p1, goal))
    pg.keyboard.press('Control+KeyZ'); F(1); ok('undo removes only the path', J(f"!G.draft.units[{f}].p&&G.draft.units[{f}].make==='tank'"))
    mouse_drag(pg, F, scr(f), at(*goal)); turn(); F(10)
    t = J("s.s.ents.filter(e=>e.t==='tank'&&e.o===0).map(e=>e.id)"); ok('the factory built the tank', len(t) == 1)
    ok('tank follows the rally path', J(f"s.byId.get({t[0]}).path.length") > 0 or J(f"G.hex.dist(s.byId.get({t[0]}).x,s.byId.get({t[0]}).y,{goal[0]},{goal[1]})") <= 1)
    for i in range(7):
        if J("s.s.nodes.some(n=>n.owner===0)"): break
        turn()
    ok('station captured', J("s.s.nodes.some(n=>n.owner===0)")); ok('station pads open for building', J("G.freePads().length") > 6)
    F(6); t = t[0]; pg.evaluate(f"()=>{{const e=__cmd.game.sim.byId.get({t});__cmd.R.look(e.x,e.y,40);__cmd.R.jump()}}"); F(3)
    pg.mouse.click(*scr(t)); F(2); ok('click selects', J("[...G.sel].join()") == str(t))
    here = J(f"[s.byId.get({t}).x,s.byId.get({t}).y]"); spot = J(f"G.hex.around({here[0]},{here[1]}).filter(q=>s.walk(s.key(...q),false)&&!s.gnd[s.key(...q)])")
    pg.mouse.click(*at(*spot[0]), button='right'); F(2); ok('right click moves', J(f"JSON.stringify(G.draft.units[{t}].p)") == json.dumps([spot[0]], separators=(',', ':')))
    far = J(f"(()=>{{for(const q of G.hex.around({spot[1][0]},{spot[1][1]}))if(s.walk(s.key(...q),false)&&!s.gnd[s.key(...q)]&&G.hex.dist(...q,{here[0]},{here[1]})===2)return q}})()")
    mouse_drag(pg, F, scr(t), at(*far)); p2 = J(f"G.draft.units[{t}].p"); ok('dragging from a unit draws its path', p2 and p2[-1] == far, (p2, far))
    stop = at(*far); mouse_drag(pg, F, stop, at(*spot[0])); p3 = J(f"G.draft.units[{t}].p"); ok('a stop can be dragged somewhere else', p3 and p3[-1] == spot[0], (p3, spot[0]))
    foe = pg.evaluate("([x,y])=>{const s=__cmd.game.sim,e=s.spawn('tank',1,x,y);s.refresh();return e.id}", far); F(4)
    mouse_drag(pg, F, scr(t), scr(foe)); ok('ending a path on an enemy attacks it', J(f"G.draft.units[{t}].t") == foe, J(f"JSON.stringify(G.draft.units[{t}])"))
    pg.evaluate(f"()=>{{const s=__cmd.game.sim,e=s.byId.get({foe});e.dead=1;s.s.ents=s.s.ents.filter(q=>q!==e);s.refresh()}}"); pg.keyboard.press('Escape'); F(2)
    pg.mouse.dblclick(*scr(t)); F(2); ok('double click opens upgrades', J("G.menuOf&&G.menuOf.k") == 'up')
    pg.evaluate("()=>{__cmd.game.sim.s.players[0].energy=3000}"); pg.click('[data-u=gun]'); F(1); ok('upgrade queued', J("G.draft.ups.length") == 1); pg.click('[data-u=gun]'); F(1); ok('upgrade taken back', J("G.draft.ups.length") == 0)
    pg.keyboard.press('Escape'); pg.keyboard.press('Escape'); F(1); pg.keyboard.press('KeyX'); F(2); ok('X lights up what can be upgraded', J("G.mode") == 'up'); pg.mouse.click(*scr(t)); F(1); ok('picking one opens its upgrades', J("G.menuOf&&G.menuOf.k") == 'up')
    pg.keyboard.press('Escape'); F(1)
    c = scr(t); pg.mouse.move(c[0] - 70, c[1] - 90); pg.mouse.down(); pg.mouse.move(c[0], c[1]); pg.mouse.move(c[0] + 70, c[1] + 70); pg.mouse.up(); F(2); ok('box select', t in J("[...G.sel]"))
    pg.keyboard.press('Control+Digit1'); pg.keyboard.press('Escape'); F(1); ok('deselect', J("G.sel.size") == 0); pg.keyboard.press('Digit1'); F(1); ok('group recall', t in J("[...G.sel]"))
    d = pg.evaluate(f"()=>{{const s=__cmd.game.sim,e=s.byId.get({t}),q=__cmd.hex.around(e.x,e.y).find(q=>s.walk(s.key(...q),true)&&!s.air[s.key(...q)]),d=s.spawn('drone',0,...q);s.refresh();__cmd.select([d.id]);return [d.id,d.x,d.y]}}"); F(3)
    pg.keyboard.press('KeyC'); F(2); tg = J(f"G.hex.around({d[1]},{d[2]}).find(q=>s.inside(...q))"); pg.mouse.click(*at(*tg)); F(2); ok('orbital strike aimed', J(f"JSON.stringify(G.draft.units[{d[0]}].sp)") == json.dumps(tg, separators=(',', ':'))); ok('orbital strike reserves energy', pg.inner_text('#en') == '2700', pg.inner_text('#en'))
    pg.keyboard.press('Backspace'); F(1); turn(); F(4)
    pg.click('#brew'); F(10); ok('replay runs', 'Replay' in pg.inner_text('#trn')); pg.click('#exec'); F(3); ok('replay stops', J("g.phase") == 'plan')
    pg.click('#bspd'); ok('speed button', pg.inner_text('#bspd') == '2X'); pg.click('#bspd'); pg.click('#bspd')
    pg.click('#bmenu'); pg.click('#p3'); pg.select_option('#s1', '1'); F(3); ok('graphics switch live', J("G.R.q") == 1)
    T = J("s.s.turn")
    with pg.expect_download() as dl: pg.click('#sex')
    path = os.path.join(tempfile.mkdtemp(), 'save.json'); dl.value.save_as(path); sv = json.load(open(path)); ok('export writes a save file', sv['app'] == 'countermand' and 'cm_save' in sv['data'] and dl.value.suggested_filename.endswith('.json'))
    ok('junk is refused on import', 'not a Countermand' in pg.evaluate("()=>__cmd.importData('{\"a\":1}')") and 'not a Countermand' in pg.evaluate("()=>__cmd.importData('zzz')"))
    pg.evaluate("()=>{localStorage.removeItem('cm_save');localStorage.removeItem('cm_tut')}")
    with pg.expect_navigation(): pg.set_input_files('#sfl', path)
    F(3); ok('import restores the battle', pg.evaluate("()=>!!localStorage.getItem('cm_save')&&!!document.getElementById('m0')"))
    pg.click('#m0'); F(5); ok('continue saved battle', J("s.s.turn") == T, (J("s.s.turn"), T))
    pg.evaluate("()=>{const s=__cmd.game.sim,e=s.s.ents.find(e=>e.t==='hq'&&e.o===1);e.hp=1;const q=__cmd.hex.around(e.x,e.y).map(q=>__cmd.hex.around(...q)).flat().find(q=>s.walk(s.key(...q),false)&&!s.gnd[s.key(...q)]);const t=s.spawn('tank',0,...q);t.tgt=e.id;s.refresh()}")
    turn(); ok('win screen', 'You won' in pg.inner_text('#dlg'), pg.inner_text('#dlg')[:80]); pg.screenshot(path='shots/win.png')
    pg.click('#o1'); F(2); ok('play again lobby', 'PLAYERS' in pg.inner_text('#dlg').upper()); pg.click('#lx'); pg.click('#m2'); pg.click('#n5'); F(2); pg.click('#lgo'); F(2)
    ok('pass and play hands over', 'Player 1' in pg.inner_text('#dlg')); pg.click('#ho'); pg.click('#exec'); F(2); ok('second player', 'Player 2' in pg.inner_text('#dlg')); pg.click('#ho'); pg.click('#exec'); F(2); ok('both locked, runs', J("g.phase") == 'run')
    b.close()

def touch_run(p):
    b, pg = page(p, 844, 390, touch=True, q=0); F, J, turn, at, scr = tools(pg); T = Touch(pg); 
    def tapel(sel):
        l = pg.locator(sel); l.scroll_into_view_if_needed(); r = l.bounding_box(); T.tap(r['x'] + r['width'] / 2, r['y'] + r['height'] / 2); pg.wait_for_timeout(40)
    F(5); tapel('#m1'); pg.wait_for_timeout(120); tapel('#lgo'); pg.evaluate("()=>__cmd.R.jump()"); F(10); ok('touch: battle starts from taps', J("g&&g.phase") == 'plan')
    small = pg.evaluate("()=>[...document.querySelectorAll('#hud button')].filter(b=>b.offsetParent).map(b=>{const r=b.getBoundingClientRect();return [b.id||b.dataset.g,Math.round(r.width),Math.round(r.height)]}).filter(q=>q[1]<44||q[2]<44)"); ok('touch: every button is at least 44 px', not small, small)
    tapel('#bbuild'); F(2); pad = J("G.freePads()[0]"); T.tap(*at(*pad)); F(2); tapel('[data-b=factory]'); F(2); ok('touch: build on a pad with three taps', J("G.draft.builds.length") == 1)
    tapel('#bundo'); F(1); ok('touch: undo', J("G.draft.builds.length") == 0)
    x0 = J("G.R.rig.tx"); T.drag((500, 150), (380, 190)); T.up(0); F(3); ok('touch: one finger on the ground moves the view', abs(J("G.R.rig.tx") - x0) > 1 and J("G.sel.size") == 0)
    d0, y0 = J("G.R.rig.td"), J("G.R.rig.ty"); T.down(0, 380, 195); T.down(1, 460, 195)
    for k in range(1, 9): T.move(0, 380 - 8 * k, 195 - k * 0.6); T.move(1, 460 + 8 * k, 195 + k * 0.6)
    T.up(1); T.up(0); F(3); ok('touch: pinch zooms in', J("G.R.rig.td") < d0 * 0.8, (d0, J("G.R.rig.td"))); ok('touch: a pinch does not spin the view', abs(J("G.R.rig.ty") - y0) < 1e-6, J("G.R.rig.ty"))
    import math
    T.down(0, 340, 195); T.down(1, 500, 195)
    for k in range(1, 13): a = k * 0.06; T.move(0, 420 - 80 * math.cos(a), 195 - 80 * math.sin(a)); T.move(1, 420 + 80 * math.cos(a), 195 + 80 * math.sin(a))
    T.up(1); T.up(0); F(3); ok('touch: a clear twist turns the view', abs(J("G.R.rig.ty") - y0) > 0.3, J("G.R.rig.ty"))
    ids = pg.evaluate("()=>{const G=__cmd,s=G.game.sim;G.R.rig.ty=0;const a=s.spawn('tank',0,4,8),b=s.spawn('tank',0,5,9),c=s.spawn('hover',0,4,10),f=s.spawn('tank',1,7,8);s.s.players[0].energy=2000;s.refresh();G.R.look(5,9,34);G.R.jump();return [a.id,b.id,c.id,f.id]}"); F(4)
    seen = []; T.drag(scr(ids[0]), at(6, 7), each=lambda: (F(1), seen.append(pg.inner_text('#tip') if not pg.is_hidden('#tip') else ''))); T.up(0); F(2)
    p1 = J(f"G.draft.units[{ids[0]}].p"); ok('touch: dragging from a unit draws its path', p1 and p1[-1] == [6, 7], p1); ok('touch: a label above the finger says what will happen', 'Move here' in seen, seen)
    seen = []; T.drag(scr(ids[1]), scr(ids[3]), each=lambda: (F(1), seen.append(pg.inner_text('#tip') if not pg.is_hidden('#tip') else ''))); T.up(0); F(2)
    ok('touch: ending on an enemy attacks', J(f"G.draft.units[{ids[1]}].t") == ids[3] and any('Attack' in q for q in seen), (J(f"JSON.stringify(G.draft.units[{ids[1]}])"), seen)); ok('touch: the label goes away', pg.is_hidden('#tip'))
    T.tap(*scr(ids[2])); F(2); ok('touch: tap selects', J("[...G.sel].join()") == str(ids[2])); T.tap(*at(6, 10)); F(2); ok('touch: tap on the ground moves the selection', J(f"JSON.stringify(G.draft.units[{ids[2]}].p)") == '[[6,10]]', J(f"JSON.stringify(G.draft.units[{ids[2]}])"))
    T.tap(*scr(ids[3])); F(2); ok('touch: tap on an enemy attacks it', J(f"G.draft.units[{ids[2]}].t") == ids[3])
    T.tap(700, 60); F(1); T.tap(700, 60); F(1)
    T.down(0, *scr(ids[0])); pg.wait_for_timeout(650); F(1); T.up(0); F(2); ok('touch: holding a unit picks up all of its kind', set(J("[...G.sel]")) == {ids[0], ids[1]}, J("[...G.sel]"))
    tapel('#sel [data-a=none]'); F(1); ok('touch: deselect button', J("G.sel.size") == 0)
    g = pg.locator('#grp button').nth(0).bounding_box(); a, c = scr(ids[0]), scr(ids[2]); T.down(5, g['x'] + 20, g['y'] + 20); T.down(6, a[0] - 60, a[1] - 60); T.move(6, a[0], a[1]); T.move(6, c[0] + 50, c[1] + 50); F(1); T.up(6); T.up(5); F(2)
    ok('touch: hold a group button and drag a box to fill it', J("G.sel.size") >= 2 and pg.inner_text('#grp button >> nth=0').strip().endswith(str(J("G.sel.size"))), (J("[...G.sel]"), pg.inner_text('#grp button >> nth=0')))
    tapel('#sel [data-a=none]'); F(1); tapel('#grp button >> nth=0'); F(1); ok('touch: tap the group to get it back', J("G.sel.size") >= 2)
    tapel('#sel [data-a=none]'); F(1); T.tap(*scr(ids[0])); pg.wait_for_timeout(60); T.tap(*scr(ids[0])); F(2); ok('touch: double tap opens upgrades', J("G.menuOf&&G.menuOf.k") == 'up'); tapel('[data-u=gun]'); F(1); ok('touch: upgrade from the list', J("G.draft.ups.length") == 1)
    tapel('#exec'); F(2); ok('touch: execute', J("g.phase") == 'run'); F(30); pg.screenshot(path='shots/phone.png'); b.close()
    for w, h in ((390, 844), (360, 740), (844, 390), (1024, 768)): # nothing may overlap or leave the screen, with a unit selected too
        b, pg = page(p, w, h, touch=True, q=0); F, J, turn, at, scr = tools(pg); F(3); pg.evaluate("()=>{document.getElementById('m1').click()}"); pg.wait_for_timeout(100); pg.evaluate("()=>{document.getElementById('lgo').click();const s=__cmd.game.sim,e=s.spawn('tank',0,4,10);s.refresh();__cmd.select([e.id])}"); F(3); pg.wait_for_timeout(300)
        bad = pg.evaluate("""()=>{const L=[...document.querySelectorAll('#tl>*,#tr>*,#bl>*,#grp>*,#br>*,#bc,#sel')].filter(e=>e.offsetParent&&e.id!=='grp').map(e=>[e.id||e.dataset.g,e.getBoundingClientRect()]),out=[];
          for(const [n,r] of L) if(r.left<-1||r.top<-1||r.right>innerWidth+1||r.bottom>innerHeight+1) out.push(n+' off screen');
          for(let i=0;i<L.length;i++)for(let j=i+1;j<L.length;j++){const a=L[i][1],b=L[j][1];if(a.left<b.right-1&&b.left<a.right-1&&a.top<b.bottom-1&&b.top<a.bottom-1)out.push(L[i][0]+' over '+L[j][0])} return out}""")
        ok(f'layout {w}x{h}: controls neither overlap nor leave the screen', not bad, bad); pg.screenshot(path=f'shots/layout_{w}x{h}.png'); b.close()

os.makedirs('shots', exist_ok=True)
with sync_playwright() as p:
    if 'touch' not in sys.argv: mouse_run(p)
    if 'mouse' not in sys.argv: touch_run(p)
print('FAILED: ' + ', '.join(fails) if fails else 'ALL PASSED'); sys.exit(1 if fails else 0)
