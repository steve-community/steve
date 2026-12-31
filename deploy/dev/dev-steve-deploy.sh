#!/bin/bash
#
# SteVe - SteckdosenVerwaltung - https://github.com/steve-community/steve
# Copyright (C) 2013-2026 SteVe Community Team
# All Rights Reserved.
#
# This program is free software: you can redistribute it and/or modify
# it under the terms of the GNU General Public License as published by
# the Free Software Foundation, either version 3 of the License, or
# (at your option) any later version.
#
# This program is distributed in the hope that it will be useful,
# but WITHOUT ANY WARRANTY; without even the implied warranty of
# MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
# GNU General Public License for more details.
#
# You should have received a copy of the GNU General Public License
# along with this program.  If not, see <https://www.gnu.org/licenses/>.
#

# Builds and deploys SteVe on the Oversight dev server. The "Deploy to VM" workflow copies the source to
# ~/steve-deploy-staging and runs this from there, as the user SteVe runs as.
#
# SteVe is built on the server because building it is also what applies its database migrations: the war
# contains none. They run against the live database while the old version is still up, after a backup.
#
# Needs Java 25 in /opt/java-25. The repository's Actions logs are public, so build output stays on the server.
set -euo pipefail

SRC=$HOME/steve-deploy-staging
APP=$HOME/steve-steve-3.13.0
CONFIG=$APP/src/main/resources/application-prod.properties
WAR=$APP/target/steve.war
BACKUPS=$HOME/steve-backups
LOG=$HOME/logs/steve-deploy.log
NEW_JAVA=${STEVE_JAVA_HOME:-/opt/java-25}
DROP_IN=${STEVE_DROP_IN:-/etc/systemd/system/steve.service.d/20-java.conf}
WAIT_SECONDS=${STEVE_WAIT_SECONDS:-120}

umask 077
say() { echo "$(date -u +%T) $*"; }
setting() { sed -n "s/^$1 *= *//p" "$CONFIG" | head -n 1 | tr -d '\r'; }

check() {
  [ -x "$NEW_JAVA/bin/java" ] || { say "Java 25 is missing: expected it in $NEW_JAVA"; return 1; }
  "$NEW_JAVA/bin/java" -version 2>&1 | grep -q 'version "25' || { say "$NEW_JAVA is not Java 25"; return 1; }
  [ -f "$CONFIG" ] || { say "SteVe's settings are missing: $CONFIG"; return 1; }
  [ "$(df --output=avail -m "$HOME" | tail -n 1)" -ge 1500 ] || { say "less than 1.5 GB of disk left"; return 1; }
}

backup() {
  mkdir -p "$BACKUPS"
  local file
  file=$BACKUPS/stevedb-$(date -u +%Y%m%dT%H%M%SZ).sql.gz
  MYSQL_PWD=$(setting db.password) mysqldump --single-transaction --no-tablespaces --routines --triggers \
    -h 127.0.0.1 -u "$(setting db.user)" "$(setting db.schema)" 2>>"$LOG" | gzip > "$file"
  zcat "$file" | tail -n 1 | grep -q "Dump completed" || { say "backup is incomplete: $file"; return 1; }
  say "database backup: $file"
}

build() {
  cp "$CONFIG" "$SRC/src/main/resources/application-prod.properties"
  (cd "$SRC" && JAVA_HOME=$NEW_JAVA MAVEN_OPTS=-Xmx1g \
    bash ./mvnw -B clean package -Pprod,mysql -DskipTests -Dmaven.javadoc.skip=true) >>"$LOG" 2>&1
}

restart() { sudo systemctl daemon-reload && sudo systemctl restart steve; }

# Running is not enough: a SteVe that fails on startup is restarted by systemd and looks active in between.
wait_until_up() {
  local url end
  url=http://127.0.0.1:$(setting http.port)/$(setting context.path)/manager/signin
  end=$((SECONDS + WAIT_SECONDS))
  while [ $SECONDS -lt $end ]; do
    if curl -fsS -o /dev/null --max-time 5 "$url" 2>/dev/null; then return 0; fi
    sleep 3
  done
  return 1
}

use_new_java() {
  sudo tee "$DROP_IN" >/dev/null <<UNIT
[Service]
ExecStart=
ExecStart=$NEW_JAVA/bin/java -jar $WAR
UNIT
}

# The migrations stay applied: the old version works with them, and the backup is there if it ever does not.
roll_back() {
  mv -f "$WAR.previous" "$WAR"
  if [ "$had_drop_in" = no ]; then sudo rm -f "$DROP_IN"; fi
  restart
  wait_until_up
}

mkdir -p "$(dirname "$LOG")"
exec 9>"$HOME/.steve-deploy.lock"
flock -n 9 || { say "another deploy is running"; exit 1; }
echo "=== $(date -u +%FT%TZ)" >>"$LOG"

check
backup
say "building; the output goes to $LOG on the server"
build || { say "build failed, the running SteVe was not replaced; see $LOG on the server"; exit 1; }

had_drop_in=no
if [ -f "$DROP_IN" ]; then had_drop_in=yes; fi
cp "$SRC/target/steve.war" "$WAR.new"
cp -p "$WAR" "$WAR.previous"
mv -f "$WAR.new" "$WAR"

if use_new_java && restart && wait_until_up; then
  say "SteVe is up on the new version; the old one is kept as $WAR.previous"
  exit 0
fi

say "the new version did not come up, going back"
if roll_back; then say "back on the old version"; else say "SteVe is DOWN"; fi
say "see: sudo journalctl -u steve"
exit 1
