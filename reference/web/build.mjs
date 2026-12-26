// Builds the game twice from the same source:
//   dist/index.html  one self-contained file, wrapped by the Android and Linux apps and served to LAN guests
//   docs/            the same game as a small website (page, script, fonts, icons, offline support) for GitHub Pages
import { build } from 'esbuild'; import fs from 'fs'; import crypto from 'crypto'; import { execFileSync } from 'child_process';
const r = await build({ entryPoints: ['src/main.js'], bundle: true, minify: !process.argv.includes('--dev'), format: 'iife', target: 'es2021', write: false, legalComments: 'none' });
const font = w => `node_modules/@fontsource/saira-semi-condensed/files/saira-semi-condensed-latin-${w}-normal.woff2`;
const face = (w, src) => `@font-face{font-family:Saira;font-weight:${w};font-display:swap;src:url(${src}) format("woff2")}`;
const js = r.outputFiles[0].text, src = fs.readFileSync('src/index.html', 'utf8');

const single = src.replace(/<!--WEB-->[\s\S]*?<!--\/WEB-->\n/, '').replace('/*FONTS*/', () => [500, 700].map(w => face(w, `data:font/woff2;base64,${fs.readFileSync(font(w)).toString('base64')}`)).join(''))
  .replace('/*GAME*/', () => js.replace(/<\/script/gi, '<\\/script'));
fs.mkdirSync('dist', { recursive: true }); fs.writeFileSync('dist/index.html', single);

fs.rmSync('docs', { recursive: true, force: true }); fs.mkdirSync('docs/fonts', { recursive: true });
for (const w of [500, 700]) fs.copyFileSync(font(w), `docs/fonts/saira-${w}.woff2`);
fs.writeFileSync('docs/countermand.js', js);
fs.writeFileSync('docs/index.html', src.replace(/<!--\/?WEB-->\n/g, '').replace('/*FONTS*/', () => [500, 700].map(w => face(w, `fonts/saira-${w}.woff2`)).join('')).replace('<script>/*GAME*/</script>', '<script src="countermand.js"></script>'));
fs.copyFileSync('icon.svg', 'docs/icon.svg');
for (const n of [192, 512]) execFileSync('rsvg-convert', ['-w', n, '-h', n, 'icon.svg', '-o', `docs/icon-${n}.png`]);
fs.writeFileSync('docs/manifest.webmanifest', JSON.stringify({ name: 'Countermand', short_name: 'Countermand', description: 'Simultaneous-turn strategy. Plan in secret, then watch both plans collide.', start_url: './', scope: './', display: 'fullscreen', display_override: ['fullscreen', 'standalone'], orientation: 'any', background_color: '#0a1016', theme_color: '#0a1016',
  icons: [{ src: 'icon-192.png', sizes: '192x192', type: 'image/png' }, { src: 'icon-512.png', sizes: '512x512', type: 'image/png' }, { src: 'icon-512.png', sizes: '512x512', type: 'image/png', purpose: 'maskable' }, { src: 'icon.svg', sizes: 'any', type: 'image/svg+xml' }] }, null, 1));
fs.writeFileSync('docs/.nojekyll', ''); // serve the files as they are
const files = ['index.html', 'countermand.js', 'fonts/saira-500.woff2', 'fonts/saira-700.woff2', 'manifest.webmanifest', 'icon.svg', 'icon-192.png', 'icon-512.png'];
const stamp = crypto.createHash('sha1').update(files.map(f => fs.readFileSync('docs/' + f)).reduce((a, b) => Buffer.concat([a, b]))).digest('hex').slice(0, 10);
fs.writeFileSync('docs/sw.js', fs.readFileSync('src/sw.js', 'utf8').replace('__STAMP__', stamp).replace('__FILES__', JSON.stringify(['./', ...files])));
const kb = f => (fs.statSync(f).size / 1024).toFixed(0) + ' KB';
console.log('dist/index.html', kb('dist/index.html'), '| docs/countermand.js', kb('docs/countermand.js'), 'build', stamp);
