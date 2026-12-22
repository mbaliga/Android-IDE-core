#!/bin/bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Puts a finished package where a phone would and loads the confinement Ubuntu Touch gives it, made from
# UBports' own templates. Then package_check.py uses the core from inside that confinement.
#   sudo tools/confined.sh <the .click file> <a checkout of apparmor-easyprof-ubuntu> <policy version>
set -euo pipefail
click=$1 templates=$(cd "$2" && pwd) policy=$3
read -r name version < <(dpkg-deb -I "$click" manifest | python3 -c 'import json,sys; m=json.load(sys.stdin); print(m["name"], m["version"])')
app=/opt/click.ubuntu.com/$name/$version
rm -rf "$app"
mkdir -p "$app"
dpkg-deb -x "$click" "$app"
[ -e /usr/share/apparmor/hardware ] || ln -s "$templates/data/hardware" /usr/share/apparmor/hardware
groups=$(python3 -c 'import json,sys; print(",".join(json.load(open(sys.argv[1]))["policy_groups"]))' "$app/fonebrew.apparmor")
profile=${name}_fonebrew_$version
aa-easyprof --no-verify -t ubuntu-sdk --policy-vendor=ubuntu --policy-version="$policy" \
  --templates-dir="$templates/data/templates" --policy-groups-dir="$templates/data/policygroups" -p "$groups" --profile-name="$profile" \
  --template-var="@{APP_PKGNAME}=$name" --template-var="@{APP_VERSION}=$version" --template-var='@{APP_APPNAME}=fonebrew' \
  --template-var='@{CLICK_DIR}=/opt/click.ubuntu.com' --template-var='@{APP_ID_DBUS}=fonebrew' --template-var='@{APP_PKGNAME_DBUS}=fonebrew' >"/tmp/$profile.aa"
apparmor_parser -r "/tmp/$profile.aa"
echo "$app $profile"
