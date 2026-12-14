#!/usr/bin/env bash
# Installs the .deb on a throwaway computer (GitHub), starts the program on a virtual screen and takes
# pictures of every screen. Run it only there: it changes settings and cleans the caches of the user.
set -euo pipefail
[ -n "${GITHUB_ACTIONS:-}" ] || { echo "only on GitHub" >&2; exit 1; }
cd "$(dirname "$0")/.."
out=$PWD/linux-check; mkdir -p "$out"
config=$HOME/.config/OptiCore
app=/opt/opticore/bin/OptiCore

sudo apt-get install -y -q ./dist/OptiCore-*-linux-x64.deb
dpkg -I dist/OptiCore-*-linux-x64.deb | tee "$out/deb.txt"
desktop-file-validate /usr/share/applications/opticore.desktop
missing=$(find /opt/opticore -name '*.so' -exec ldd {} + | grep 'not found' | grep -v 'libjvm\|libjava' || true)
[ -z "$missing" ] || echo "not found: $missing"

export DISPLAY=:77
Xvfb :77 -screen 0 1280x820x24 & xvfb=$!
trap 'kill $xvfb 2>/dev/null || true' EXIT
sleep 2; openbox & sleep 1
shot() { import -window root "$out/$1.png"; }
wait_window() { for _ in $(seq 40); do xdotool search --onlyvisible --name "$1" >/dev/null 2>&1 && return; sleep 1; done; echo "no window $1"; shot "failed"; cat "$config"/*.log || true; exit 1; }

tap() { xdotool mousemove "$1" "$2" click 1; }
close_window() {
  xdotool key alt+F4
  for _ in $(seq 15); do kill -0 $pid 2>/dev/null || return 0; sleep 1; done
  echo "closing the window does not end the program"; shot failed; exit 1
}
# here the password question is answered without a person
sudo mkdir -p /etc/polkit-1/localauthority/50-local.d
printf '[check]\nIdentity=unix-user:*\nAction=org.freedesktop.policykit.exec\nResultAny=yes\nResultInactive=yes\nResultActive=yes\n' | sudo tee /etc/polkit-1/localauthority/50-local.d/check.pkla >/dev/null

echo "== first start: the language window"
$app & pid=$!
wait_window OptiCore; sleep 3; shot 00-language
tap 645 304; sleep 6; shot 01-first-start; close_window

mkdir -p "$HOME/.config/autostart"
printf '[Desktop Entry]\nType=Application\nName=Chat\nComment=Messages from friends\nExec=chat --hidden\n' > "$HOME/.config/autostart/chat.desktop"
# a package nobody needs, for Cleanup
sudo apt-get -y -q autoremove >/dev/null
sudo apt-get install -y -q cowsay flatpak >/dev/null; sudo apt-mark auto cowsay
for lang in en ru; do
  mkdir -p "$config"
  echo "{\"ui\":{\"language\":\"$lang\",\"bootSequence\":false}}" > "$config/settings.json"
  mkdir -p "$HOME/.cache/thumbnails/large" "$HOME/Downloads"
  head -c 3000000 /dev/urandom > "$HOME/.cache/thumbnails/large/a.png"
  echo x > "$HOME/Downloads/setup.deb"; echo x > "$HOME/Downloads/photo.jpg"; echo x > "$HOME/Downloads/.hidden"
  $app & pid=$!
  wait_window OptiCore
  id=$(xdotool search --onlyvisible --name OptiCore | tail -1)
  xdotool windowsize "$id" 1280 780; sleep 5
  shot "$lang-overview"
  go() { xdotool mousemove --window "$id" "$1" "$2" click 1; sleep "$3"; shot "$lang-$4"; }
  go 60 119 4 cleaner;   go 1223 687 4 cleaner-ask; xdotool key Escape; sleep 1
  go 60 146 5 startup;   go 60 173 6 services
  go 60 231 3 sorter;    go 60 258 3 transfer
  go 60 285 2 network;   go 395 115 2 network-where; go 320 217 25 network-where-result
  go 498 115 3 network-dns
  go 60 312 2 benchmark; go 653 187 5 benchmark-hardware; go 556 187 4 benchmark-graphics
  go 60 361 2 update;    go 60 390 2 journal;   go 60 419 2 settings
  if [ $lang = en ]; then
  go 60 146 2 startup-again; tap 252 198; sleep 1; tap 295 267; sleep 2; shot en-startup-ask
  xdotool key Return; sleep 3; shot en-startup-off; grep -q "^Hidden=true" "$HOME/.config/autostart/chat.desktop"
  fi
  if [ $lang = en ]; then # the buttons of the questions stand elsewhere in another language
  go 60 119 3 cleaner-again
  tap 1170 320; sleep 2; tap 793 375; sleep 8; shot "$lang-cleaner-packages"
  [ -z "$(ls /var/cache/apt/archives/*.deb 2>/dev/null)" ] || echo "packages are still there"
  tap 1140 410; sleep 2; shot "$lang-cleaner-unneeded-ask"; xdotool key Escape; sleep 1; tap 1204 410; sleep 2; shot "$lang-cleaner-unneeded-list"; xdotool key Escape; sleep 1
  tap 1195 722; sleep 2; shot "$lang-cleaner-sure"; tap 788 349; sleep 5; shot "$lang-cleaner-done"
  test ! -e "$HOME/.cache/thumbnails/large/a.png"
  fi
  close_window
done

echo "== drawn through OpenGL"
JAVA_TOOL_OPTIONS=-Dprism.forceGPU=true $app & pid=$!
wait_window OptiCore; id=$(xdotool search --onlyvisible --name OptiCore | tail -1); xdotool windowsize "$id" 1280 780; sleep 5
lang=gl; go 60 312 2 benchmark; go 556 187 4 graphics; go 285 315 12 balls; xdotool key Escape; sleep 2; close_window

echo "== without a window"
echo x > "$HOME/.cache/thumbnails/large/a.png"; touch -d '5 days ago' "$HOME/.cache/thumbnails/large/a.png" "$HOME"/Downloads/*
$app --auto-clean; test ! -e "$HOME/.cache/thumbnails/large/a.png"
$app --auto-sort; (cd "$HOME/Downloads"; find . -type f) | sort | tee "$out/downloads.txt"
test ! -e "$HOME/Downloads/setup.deb"; test -e "$HOME/Downloads/.hidden"
sudo $app --clean-only=packages --min-age=0 | tee "$out/admin.txt"
grep -q '^cleaned ' "$out/admin.txt"

echo "== packages and parts of Flatpak nobody needs"
apt-get -s autoremove | grep Remv
$app --clean-only=unused-packages | grep -q 'no rights'; command -v /usr/games/cowsay
sudo $app --clean-only=unused-packages | tee "$out/packages.txt"; [ ! -e /usr/games/cowsay ]
grep -Eq '^cleaned [1-9][0-9]* 1 0' "$out/packages.txt"; dpkg -s opticore flatpak >/dev/null
flatpak remote-add --user --if-not-exists flathub https://dl.flathub.org/repo/flathub.flatpakrepo
flatpak install --user -y --noninteractive flathub org.gtk.Gtk3theme.Adwaita-dark//3.22
flatpak pin --user; flatpak pin --user --remove runtime/org.gtk.Gtk3theme.Adwaita-dark/x86_64/3.22 || true
flatpak uninstall --unused < /dev/null | cat -A || true
LC_ALL=C flatpak list --all --columns=application,branch,size | cat -A
echo '{"ui":{"language":"en","bootSequence":false},"cleaner":{"selected":["unused-flatpak"]}}' > "$config/settings.json"
$app --auto-clean; tail -3 "$config/actions.log"; flatpak list --all --user
tail -1 "$config/actions.log" | grep -Eq 'freed [0-9.]*[1-9][0-9.]* .*deleted 1'
[ -z "$(flatpak list --all --user | grep Adwaita || true)" ]

echo "== old versions of Snap and the old system log"
sudo snap install hello-world --revision=28 && sudo snap refresh hello-world --revision=29; snap list --all | tee "$out/snaps.txt"
grep -q disabled "$out/snaps.txt"
sudo $app --clean-only=snap-old | tee -a "$out/admin.txt"; snap list --all
[ -z "$(snap list --all | grep disabled || true)" ]
snap list hello-world
for _ in $(seq 45); do head -c 6000000 /dev/urandom | base64 -w 30000 | systemd-cat -t check; sudo journalctl --rotate; done
journalctl --disk-usage
sudo $app --clean-only=system-log | tee "$out/log.txt"; journalctl --disk-usage
grep -Eq '^cleaned [1-9][0-9]* [1-9]' "$out/log.txt"
systemd-analyze time; systemd-analyze blame --no-pager | head -20; systemd-analyze critical-chain --no-pager
systemd-analyze calendar 'Fri *-*-* 18:00:00' '*-*-* 03:30:00'

echo "== the archive"
mkdir unpacked; tar -C unpacked -xzf dist/OptiCore-*-linux-x64.tar.gz
unpacked/OptiCore/bin/OptiCore --clean-only=nothing | grep -q 'unknown category'

echo "== updates"
srv=$PWD/update-server; mkdir -p "$srv/api/releases" "$srv/dl" update-classes
javac -cp "target/app/*" -d update-classes packaging/check/UpdateCheck.java
instead() { # puts the check in the place of the main class of a packaged program: folder with "lib", sudo or nothing
  $2 cp -r update-classes "$1/lib/app/check"
  $2 sed -i 's/^app.mainclass=.*/app.mainclass=com.winx.update.UpdateCheck/; 0,/^app.classpath=/s//app.classpath=$APPDIR\/check\n&/' "$1/lib/app/OptiCore.cfg"
}
instead unpacked/OptiCore ""
cp -r unpacked new; echo new > new/OptiCore/lib/app/new.txt; touch unpacked/OptiCore/mine.txt
tar -C new -czf "$srv/dl/OptiCore-99.0-linux-x64.tar.gz" OptiCore
dpkg-deb -R dist/OptiCore-*-linux-x64.deb new-deb; sed -i 's/^Version: .*/Version: 99.0/' new-deb/DEBIAN/control; echo new > new-deb/opt/opticore/lib/app/new.txt
dpkg-deb --root-owner-group -Zgzip --build new-deb "$srv/dl/OptiCore-99.0-linux-x64.deb"
python3 - "$srv" <<'PY'
import hashlib, json, os, sys
d = sys.argv[1] + '/dl/'
json.dump({'tag_name': 'v99.0', 'assets': [{'name': n, 'size': os.path.getsize(d + n), 'digest': 'sha256:' + hashlib.sha256(open(d + n, 'rb').read()).hexdigest(),
    'browser_download_url': 'http://127.0.0.1:48777/dl/' + n} for n in os.listdir(d)]}, open(sys.argv[1] + '/api/releases/latest', 'w'))
PY
python3 -m http.server 48777 --bind 127.0.0.1 --directory "$srv" >/dev/null 2>&1 & server=$!
trap 'kill $xvfb $server 2>/dev/null || true' EXIT
sleep 2
export UPDATE_RESULT=$PWD/update-result.txt
unpacked/OptiCore/bin/OptiCore http://127.0.0.1:48777
for _ in $(seq 60); do [ -f "$UPDATE_RESULT" ] && break; sleep 1; done
cat "$UPDATE_RESULT"; ls -la unpacked/OptiCore
grep -q -- --updated "$UPDATE_RESULT"
test -f unpacked/OptiCore/lib/app/new.txt; test -f unpacked/OptiCore/mine.txt; test ! -e unpacked/OptiCore/.update

instead /opt/opticore sudo
$app http://127.0.0.1:48777 # apt puts the usual main class back, so the real program opens
wait_window OptiCore; sleep 6; shot updated-deb
dpkg -s opticore | grep -q '^Version: 99.0'; test -f /opt/opticore/lib/app/new.txt; test ! -e "$config/update"
xdotool key alt+F4

cp "$config"/*.log "$out/"
! grep -n "UnsatisfiedLink\|NoClassDef\|SEVERE" "$out"/*.log
