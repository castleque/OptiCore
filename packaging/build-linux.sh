#!/usr/bin/env bash
# Builds OptiCore for Linux (x64) with its own trimmed Java runtime, so no Java has to be installed:
#   dist/OptiCore-<version>-linux-x64.tar.gz   unpack and run OptiCore/bin/OptiCore
#   dist/OptiCore-<version>-linux-x64.deb      for Ubuntu, Debian, Mint: installs into /opt, adds a menu entry
#
# Needs a JDK 25 with jpackage, Maven and dpkg-deb. Build on an old system (Ubuntu 22.04):
# a program made on a new one does not start on older ones.
set -euo pipefail
cd "$(dirname "$0")/.."

# the version is the newest entry of the changelog ("## 3.3 | date | title")
version=$(sed -n 's/^## \([0-9]*\.[0-9]*\) |.*/\1/p' src/main/resources/com/winx/news.txt | head -1)
[ -n "$version" ] || { echo "No version in news.txt" >&2; exit 1; }
echo "> version $version"

rm -rf target/app dist/linux
mvn -q -B -DskipTests package
mkdir -p dist/linux

# the same modules and memory settings as in build-exe.ps1
modules=java.base,java.compiler,java.desktop,java.logging,java.management,java.net.http,java.scripting,java.sql,jdk.crypto.ec,jdk.httpserver,jdk.jfr,jdk.unsupported
common=(--name OptiCore --app-version "$version" --vendor OptiCore --description "Keeps the computer clean and in order" --icon packaging/winx-256.png)

echo "> jpackage: program"
jpackage --type app-image "${common[@]}" \
  --input target/app --main-jar winx.jar --main-class com.winx.Launcher \
  --add-modules "$modules" \
  --jlink-options '--strip-debug --no-header-files --no-man-pages --compress=zip-6' \
  --java-options '--enable-native-access=ALL-UNNAMED -Xms32m -XX:MaxRAMPercentage=60 -XX:MinHeapFreeRatio=10 -XX:MaxHeapFreeRatio=30 -XX:+UseSerialGC -XX:ReservedCodeCacheSize=48m -Xss512k -Dfile.encoding=UTF-8' \
  --dest dist/linux

tar -C dist/linux -czf "dist/OptiCore-$version-linux-x64.tar.gz" --owner=0 --group=0 OptiCore

echo "> deb"
# made by hand: the one from jpackage cannot be installed where the desktop has no menu folder yet
deb=dist/linux/deb
mkdir -p "$deb/DEBIAN" "$deb/opt" "$deb/usr/bin" "$deb/usr/share/applications" "$deb/usr/share/icons/hicolor/256x256/apps"
cp -r dist/linux/OptiCore "$deb/opt/opticore"
ln -s /opt/opticore/bin/OptiCore "$deb/usr/bin/opticore"
cp packaging/winx-256.png "$deb/usr/share/icons/hicolor/256x256/apps/opticore.png"
cat > "$deb/usr/share/applications/opticore.desktop" <<END
[Desktop Entry]
Type=Application
Name=OptiCore
Comment=Keeps the computer clean and in order
Comment[ru]=Следит за чистотой и порядком на компьютере
Exec=/opt/opticore/bin/OptiCore
Icon=opticore
StartupWMClass=com.winx.App
Terminal=false
Categories=Utility;
END
cat > "$deb/DEBIAN/control" <<END
Package: opticore
Version: $version
Section: utils
Priority: optional
Architecture: amd64
Installed-Size: $(du -sk "$deb/opt" | cut -f1)
Depends: libc6 (>= 2.35), libgtk-3-0, libgl1, libx11-6, libxext6, libxi6, libxrender1, libxtst6, libxxf86vm1, fontconfig
Recommends: xdg-utils, libnotify-bin, pkexec | policykit-1
Maintainer: castleque <castleque@users.noreply.github.com>
Homepage: https://github.com/castleque/OptiCore
Description: Keeps the computer clean and in order
 Cleaning of caches, sorting of downloads, files to an Android phone and back,
 an internet check and a benchmark in one program.
END
chmod -R u=rwX,go=rX "$deb"
dpkg-deb --root-owner-group -Zxz --build "$deb" "dist/OptiCore-$version-linux-x64.deb"
ls -lh dist/*linux*
