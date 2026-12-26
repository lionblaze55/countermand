# Serves the docs folder the way GitHub Pages does (static files under a sub-path) and checks that the game runs there,
# keeps its save across a reload, and still starts with the connection gone.
import subprocess, time, os, sys, tempfile
from playwright.sync_api import sync_playwright
root = tempfile.mkdtemp(); os.symlink('/home/claude/game/docs', root + '/countermand'); PORT = 8765
srv = subprocess.Popen([sys.executable, '-m', 'http.server', str(PORT), '--bind', '127.0.0.1', '--directory', root], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL); time.sleep(1)
fails = []
def ok(n, c, x=''):
    print(('PASS ' if c else 'FAIL ') + n + ('' if c else '  ' + str(x)))
    if not c: fails.append(n)
try:
    with sync_playwright() as p:
        b = p.chromium.launch(args=['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--ignore-gpu-blocklist']); c = b.new_context(viewport={'width': 844, 'height': 390}, has_touch=True, is_mobile=True); pg = c.new_page()
        missing = []; pg.on('response', lambda r: missing.append((r.status, r.url)) if r.status >= 400 else None); errs = []; pg.on('pageerror', lambda e: errs.append(str(e)[:200]))
        pg.add_init_script("try{ if(!localStorage.getItem('cm_opt')) localStorage.setItem('cm_opt', JSON.stringify({quality:0,haptic:false})) }catch(e){}")
        url = f'http://127.0.0.1:{PORT}/countermand/'; pg.goto(url); pg.wait_for_function("()=>window.__cmd&&__cmd.demo")
        ok('loads from a sub-folder with no missing files', not missing and not errs, (missing, errs))
        ok('own font is used', pg.evaluate("()=>document.fonts.ready.then(()=>document.fonts.check('700 16px Saira'))"))
        ok('offline support is installed', pg.evaluate("()=>navigator.serviceWorker.ready.then(r=>!!r.active&&r.scope)") == url)
        ok('install information is served', pg.evaluate("()=>fetch('manifest.webmanifest').then(r=>r.json()).then(m=>m.name+m.icons.length)") == 'Countermand4')
        pg.click('#m1'); pg.click('#lgo'); pg.wait_for_function("()=>__cmd.game&&__cmd.game.phase==='plan'"); pg.evaluate("()=>{__cmd.speed=20;__cmd.execute()}"); pg.wait_for_function("()=>__cmd.game.sim.s.turn===2&&__cmd.game.phase==='plan'", timeout=60000)
        pg.reload(); pg.wait_for_function("()=>window.__cmd&&__cmd.demo"); ok('the battle is still there after a reload', pg.locator('#m0').count() == 1)
        time.sleep(1); c.set_offline(True); srv.terminate(); srv.wait(); pg.reload(); pg.wait_for_function("()=>window.__cmd&&__cmd.demo", timeout=20000)
        pg.click('#m0'); pg.wait_for_function("()=>__cmd.game&&__cmd.game.phase==='plan'"); ok('starts and continues with no connection at all', pg.evaluate("()=>__cmd.game.sim.s.turn") == 2 and pg.evaluate("()=>document.fonts.check('700 16px Saira')"))
        b.close()
finally:
    if srv.poll() is None: srv.terminate()
print('FAILED: ' + ', '.join(fails) if fails else 'ALL PASSED'); sys.exit(1 if fails else 0)
