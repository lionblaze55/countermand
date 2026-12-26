// The only bridge between the page and the system: local network functions and saving an exported file, nothing else.
const { contextBridge, ipcRenderer } = require('electron');
contextBridge.exposeInMainWorld('CMNative', {
  host: (port, name) => ipcRenderer.send('host', port, name), announce: j => ipcRenderer.send('announce', j), send: (id, t) => ipcRenderer.send('send', id, t),
  drop: id => ipcRenderer.send('drop', id), stopHost: () => ipcRenderer.send('stopHost'), scan: on => ipcRenderer.send('scan', on), direct: on => ipcRenderer.invoke('direct', on), quit: () => ipcRenderer.send('quit'), saveText: (name, text) => ipcRenderer.send('saveText', name, text),
  listen: f => ipcRenderer.on('cm', (e, ev, a, b) => f(ev, a, b)),
});
