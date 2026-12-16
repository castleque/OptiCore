#!/usr/bin/env bash
# Installs and starts OptiCore on other Linux systems, each in its own container. Needs Docker.
set -uo pipefail
cd "$(dirname "$0")/.."
start='mkdir -p ~/.config/OptiCore && echo "{\"ui\":{\"language\":\"en\"}}" > ~/.config/OptiCore/settings.json
(timeout 15 xvfb-run -a $app > /tmp/out.txt 2>&1 || true)
grep "Started in" ~/.config/OptiCore/opticore0.log || { cat /tmp/out.txt; exit 1; }
! grep SEVERE ~/.config/OptiCore/opticore0.log'
deb='export DEBIAN_FRONTEND=noninteractive; apt-get update -q >/dev/null && apt-get install -y -q /dist/OptiCore-*-linux-x64.deb xvfb xauth >/tmp/apt.txt 2>&1 || { tail -20 /tmp/apt.txt; exit 1; }; app=opticore'
rpm='dnf install -y -q gtk3 libXtst libXxf86vm mesa-libGL fontconfig xorg-x11-server-Xvfb xauth gzip tar >/tmp/dnf.txt 2>&1 || { tail -20 /tmp/dnf.txt; exit 1; }; tar -C /opt -xzf /dist/OptiCore-*-linux-x64.tar.gz; app=/opt/OptiCore/bin/OptiCore'
bad=0
# A broken Docker Hub login on the runner refuses even public images: pull without it, and from the copy of
# the official images on Amazon ECR when Docker Hub still says no.
docker logout >/dev/null 2>&1 || true
pull() {
  docker pull -q "$1" >/dev/null 2>&1 && return 0
  echo "  Docker Hub refused $1, taking it from public.ecr.aws"
  docker pull -q "public.ecr.aws/docker/library/$1" >/dev/null && docker tag "public.ecr.aws/docker/library/$1" "$1"
}
check() {
  pull "$1" || { echo "[ ERR ] $1: no image"; bad=1; return; }
  if docker run --rm -v "$PWD/dist:/dist:ro" "$1" bash -c "$2
$start"; then echo "[ OK ] $1"; else echo "[ ERR ] $1"; bad=1; fi
}
for image in ubuntu:24.04 ubuntu:26.04 debian:12 debian:13; do check "$image" "$deb"; done
check fedora:latest "$rpm"
exit $bad
