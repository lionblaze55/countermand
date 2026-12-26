# Opens the built game in a headless browser. `still` stops its own clock so a test decides when frames happen.
import sys, json
from playwright.sync_api import sync_playwright
def page(p, w=1280, h=720, touch=False, still=True, q=2, dpr=1):
    b = p.chromium.launch(args=['--use-gl=angle','--use-angle=swiftshader','--enable-unsafe-swiftshader','--ignore-gpu-blocklist'])
    c = b.new_context(viewport={'width':w,'height':h}, has_touch=touch, is_mobile=touch, device_scale_factor=dpr, accept_downloads=True)
    pg = c.new_page()
    pg.on('console', lambda m: print('LOG', m.type, m.text[:600]) if m.type in ('error','warning') and 'GPU stall' not in m.text else None)
    pg.on('pageerror', lambda e: print('ERR', str(e)[:900]))
    pg.add_init_script(f"window.__still={'true' if still else 'false'}; try{{ if(!localStorage.getItem('cm_opt')) localStorage.setItem('cm_opt', JSON.stringify({{quality:{q},haptic:false}})) }}catch(e){{}}")
    pg.route('http://localhost/**', lambda r: r.fulfill(path='/home/claude/game/dist/index.html', content_type='text/html; charset=utf-8') if r.request.url.endswith('/index.html') else r.fulfill(status=404, body=''))
    pg.goto('http://localhost/index.html'); assert pg.evaluate('()=>isSecureContext&&!!crypto.subtle'); return b, pg
class Touch:
    """Real multi-finger input through the browser's own touch pipeline."""
    def __init__(self, pg): self.c = pg.context.new_cdp_session(pg); self.p = {}
    def _send(self, kind): self.c.send('Input.dispatchTouchEvent', {'type': kind, 'touchPoints': [{'x': round(x), 'y': round(y), 'id': i, 'radiusX': 8, 'radiusY': 8, 'force': 1} for i, (x, y) in self.p.items()]})
    def down(self, i, x, y): self.p[i] = (x, y); self._send('touchStart')
    def move(self, i, x, y): self.p[i] = (x, y); self._send('touchMove')
    def up(self, i): x, y = self.p.pop(i); self.c.send('Input.dispatchTouchEvent', {'type': 'touchEnd', 'touchPoints': [{'x': round(x), 'y': round(y), 'id': i}]})  # names the finger that lifts
    def tap(self, x, y, i=0): self.down(i, x, y); self.up(i)
    def drag(self, a, b, i=0, steps=8, each=None):
        self.down(i, *a)
        for k in range(1, steps + 1):
            self.move(i, a[0] + (b[0] - a[0]) * k / steps, a[1] + (b[1] - a[1]) * k / steps)
            if each: each()
