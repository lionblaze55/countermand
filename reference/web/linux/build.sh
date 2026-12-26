#!/bin/bash
# Packs the Linux version. ELECTRON is an Electron release zip for linux-x64, RUNTIME the AppImage type 2 runtime.
set -e
cd "$(dirname "$0")/.."
ELECTRON=${ELECTRON:-tools/electron.zip}; RUNTIME=${RUNTIME:-tools/runtime}; V=2.0.0; A=out/linux/Countermand
rm -rf out/linux; mkdir -p $A release
unzip -q "$ELECTRON" -d $A; mv $A/electron $A/countermand; rm -f $A/resources/default_app.asar $A/chrome-sandbox
find $A/locales -name '*.pak' ! -name 'en-US.pak' -delete
mkdir -p $A/resources/app/node_modules
cp linux/main.js linux/preload.js linux/icon.png dist/index.html $A/resources/app/; cp -r node_modules/ws $A/resources/app/node_modules/
echo "{\"name\":\"countermand\",\"productName\":\"Countermand\",\"version\":\"$V\",\"main\":\"main.js\"}" > $A/resources/app/package.json
cp linux/launch.sh $A/countermand.sh; cp linux/icon.png $A/countermand.png; chmod +x $A/countermand.sh
tar -C out/linux -czf release/countermand-$V-linux-x64.tar.gz Countermand
cp linux/launch.sh $A/AppRun; chmod +x $A/AppRun; ln -s countermand.png $A/.DirIcon
printf '[Desktop Entry]\nType=Application\nName=Countermand\nComment=Simultaneous turn strategy\nExec=countermand\nIcon=countermand\nCategories=Game;StrategyGame;\nTerminal=false\n' > $A/countermand.desktop
mksquashfs $A out/linux/img -root-owned -noappend -comp zstd -Xcompression-level 15 -quiet -no-progress
cat "$RUNTIME" out/linux/img > release/Countermand-$V-x86_64.AppImage; chmod +x release/Countermand-$V-x86_64.AppImage; ls -la release
