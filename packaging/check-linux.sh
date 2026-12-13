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
  go 60 177 3 sorter;    go 60 204 3 transfer
  go 60 231 2 network;   go 395 115 2 network-where; go 320 217 25 network-where-result
  go 498 115 3 network-dns
  go 60 258 2 benchmark; go 653 187 5 benchmark-hardware; go 556 187 4 benchmark-graphics
  go 60 307 2 journal;   go 60 336 2 settings
  if [ $lang = en ]; then # the buttons of the questions stand elsewhere in another language
  go 60 119 3 cleaner-again
  tap 1170 320; sleep 2; tap 793 375; sleep 8; shot "$lang-cleaner-packages"
  [ -z "$(ls /var/cache/apt/archives/*.deb 2>/dev/null)" ] || echo "packages are still there"
  tap 1195 722; sleep 2; shot "$lang-cleaner-sure"; tap 788 349; sleep 5; shot "$lang-cleaner-done"
  test ! -e "$HOME/.cache/thumbnails/large/a.png"
  fi
  close_window
done

echo "== drawn through OpenGL"
JAVA_TOOL_OPTIONS=-Dprism.forceGPU=true $app & pid=$!
wait_window OptiCore; id=$(xdotool search --onlyvisible --name OptiCore | tail -1); xdotool windowsize "$id" 1280 780; sleep 5
lang=gl; go 60 258 2 benchmark; go 556 187 4 graphics; go 285 315 12 balls; xdotool key Escape; sleep 2; close_window

echo "== without a window"
echo x > "$HOME/.cache/thumbnails/large/a.png"; touch -d '5 days ago' "$HOME/.cache/thumbnails/large/a.png" "$HOME"/Downloads/*
$app --auto-clean; test ! -e "$HOME/.cache/thumbnails/large/a.png"
$app --auto-sort; (cd "$HOME/Downloads"; find . -type f) | sort | tee "$out/downloads.txt"
test ! -e "$HOME/Downloads/setup.deb"; test -e "$HOME/Downloads/.hidden"
sudo $app --clean-only=packages --min-age=0 | tee "$out/admin.txt"
grep -q '^cleaned ' "$out/admin.txt"
systemd-analyze calendar 'Fri *-*-* 18:00:00' '*-*-* 03:30:00'

echo "== the archive"
mkdir unpacked; tar -C unpacked -xzf dist/OptiCore-*-linux-x64.tar.gz
unpacked/OptiCore/bin/OptiCore --clean-only=nothing | grep -q 'unknown category'

cp "$config"/*.log "$out/"
! grep -n "UnsatisfiedLink\|NoClassDef\|SEVERE" "$out"/*.log
