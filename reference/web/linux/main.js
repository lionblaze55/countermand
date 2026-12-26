// Linux app: opens the game in its own window and gives it local network play (hosting and finding games).
const { app, BrowserWindow, ipcMain, shell, Menu, session, protocol, dialog } = require('electron');
const http = require('http'), fs = require('fs'), path = require('path'), os = require('os'), dgram = require('dgram');
const { WebSocketServer } = require('ws');
const PORT = 47800, FIND = 47801; // game port (TCP) and the port games announce themselves on (UDP)
const page = path.join(__dirname, 'index.html');
let win, server, wss, conns = new Map(), nextId = 1, beacon, timer, info = null, finder;
// the page gets a real address instead of a file path, because Chromium can lose saved data of file:// pages
protocol.registerSchemesAsPrivileged([{ scheme: 'app', privileges: { standard: true, secure: true, supportFetchAPI: true } }]);
app.commandLine.appendSwitch('ignore-gpu-blocklist');
app.commandLine.appendSwitch('enable-features', 'WaylandWindowDecorations');
if (!process.env.COUNTERMAND_X11) app.commandLine.appendSwitch('ozone-platform-hint', 'auto');

const tell = (ev, a, b) => { if (win && !win.isDestroyed()) win.webContents.send('cm', ev, a, b); };
const ips = () => Object.values(os.networkInterfaces()).flat().filter(i => i && i.family === 'IPv4' && !i.internal).map(i => i.address)
  .sort((a, b) => /^(192\.168|10\.|172\.)/.test(b) - /^(192\.168|10\.|172\.)/.test(a));
const broadcasts = () => ['255.255.255.255', ...Object.values(os.networkInterfaces()).flat().filter(i => i && i.family === 'IPv4' && !i.internal)
  .map(i => i.address.split('.').map((v, k) => (+v & +i.netmask.split('.')[k]) | (~i.netmask.split('.')[k] & 255)).join('.'))];

function stopHost() {
  clearInterval(timer); info = null; for (const c of conns.values()) c.terminate(); conns.clear();
  if (wss) wss.close(); if (server) server.close(); if (beacon) try { beacon.close(); } catch {} wss = server = beacon = null;
}
ipcMain.on('host', (e, port, name) => {
  stopHost();
  // a plain browser on the same network gets the game itself from here
  server = http.createServer((q, r) => { if (q.url === '/' || q.url.startsWith('/?') || q.url === '/index.html') { r.writeHead(200, { 'content-type': 'text/html; charset=utf-8', 'cache-control': 'no-store' }); fs.createReadStream(page).pipe(r); } else { r.writeHead(404); r.end(); } });
  wss = new WebSocketServer({ server, maxPayload: 4e6 }); wss.on('error', () => {});
  wss.on('connection', ws => { const id = 'c' + nextId++; conns.set(id, ws); tell('open', id); ws.on('message', m => tell('text', id, m.toString())); ws.on('close', () => { conns.delete(id); tell('close', id); }); ws.on('error', () => {}); });
  server.on('error', x => { tell('error', x.code === 'EADDRINUSE' ? 'Another game is already hosting on this computer.' : 'Could not open the network port.'); });
  server.listen(port || PORT, '0.0.0.0', () => {
    tell('hosting', JSON.stringify({ ips: ips() })); info = { n: name };
    beacon = dgram.createSocket('udp4'); beacon.on('error', () => {}); beacon.bind(() => { beacon.setBroadcast(true); });
    timer = setInterval(() => { const b = Buffer.from(JSON.stringify({ cm: 1, ...info })); for (const a of new Set(broadcasts())) beacon.send(b, FIND, a, () => {}); }, 1500);
  });
});
ipcMain.on('announce', (e, j) => { try { info = JSON.parse(j); } catch {} });
ipcMain.on('send', (e, id, t) => { const c = conns.get(id); if (c && c.readyState === 1) c.send(t); });
ipcMain.on('drop', (e, id) => conns.get(id)?.close());
ipcMain.on('stopHost', stopHost);
ipcMain.on('scan', (e, on) => {
  if (finder) { try { finder.close(); } catch {} finder = null; } if (!on) return;
  finder = dgram.createSocket({ type: 'udp4', reuseAddr: true }); finder.on('error', () => {});
  finder.on('message', (m, r) => { try { const o = JSON.parse(m); if (o.cm) tell('lan', JSON.stringify(o), r.address); } catch {} }); finder.bind(FIND);
});
// a system-wide proxy can't reach machines on the local network, so local games skip it; online rooms use it again
ipcMain.handle('direct', (e, on) => session.defaultSession.setProxy({ mode: on ? 'direct' : 'system' }));
ipcMain.on('quit', () => app.quit());
// exporting a save: the player picks where the file goes
ipcMain.on('saveText', async (e, name, text) => { const r = await dialog.showSaveDialog(win, { defaultPath: String(name).replace(/[^\w.-]/g, '_'), filters: [{ name: 'Countermand save', extensions: ['json'] }] }); if (!r.canceled && r.filePath) try { fs.writeFileSync(r.filePath, String(text)); } catch { /* the folder was not writable */ } });

app.whenReady().then(() => {
  protocol.handle('app', q => new URL(q.url).pathname === '/index.html' ? new Response(fs.readFileSync(page), { headers: { 'content-type': 'text/html; charset=utf-8' } }) : new Response('', { status: 404 }));
  Menu.setApplicationMenu(null);
  win = new BrowserWindow({ width: 1440, height: 860, minWidth: 800, minHeight: 480, title: 'Countermand', backgroundColor: '#0a1016', autoHideMenuBar: true, icon: path.join(__dirname, 'icon.png'),
    webPreferences: { preload: path.join(__dirname, 'preload.js'), contextIsolation: true, nodeIntegration: false, sandbox: true, backgroundThrottling: false } });
  win.loadURL('app://countermand/index.html');
  win.webContents.on('before-input-event', (e, i) => { if (i.type === 'keyDown' && (i.key === 'F11' || (i.alt && i.key === 'Enter'))) { win.setFullScreen(!win.isFullScreen()); e.preventDefault(); } if (i.type === 'keyDown' && i.key === 'F12' && process.env.COUNTERMAND_DEV) win.webContents.toggleDevTools(); });
  win.webContents.setWindowOpenHandler(({ url }) => { if (/^https:/.test(url)) shell.openExternal(url); return { action: 'deny' }; });
  win.webContents.on('will-navigate', e => e.preventDefault());
});
app.on('before-quit', () => { try { session.defaultSession.flushStorageData(); } catch {} });
app.on('window-all-closed', () => { stopHost(); app.quit(); });
