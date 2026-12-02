#!/bin/bash
# Starts a lab server in the background with the freshly built plugin jar and lab/config.yml.
# RUN=run (Paper 1.21.11, default) | run-folia (Folia 1.21.11) | run-1206 (Paper 1.20.6) | run-26 (Paper 26.3)
# Server jars go in lab/jars/ as paper-1.21.11.jar, folia-1.21.11.jar, paper-1.20.6.jar, paper-26.3.jar
# (from https://papermc.io/downloads), plus PlaceholderAPI.jar for the Paper run. The server's PID is written to <RUN>/server.pid.
set -e
LAB="$(cd "$(dirname "$0")" && pwd)"
RUN="${RUN:-run}"
DIR="$LAB/$RUN"
case "$RUN" in
  run) JAR=paper-1.21.11.jar ;;
  run-folia) JAR=folia-1.21.11.jar ;;
  run-1206) JAR=paper-1.20.6.jar ;;
  run-26) JAR=paper-26.3.jar ;;
  *) echo "unknown RUN=$RUN" >&2; exit 1 ;;
esac
mkdir -p "$DIR/plugins/PandaCombat"
[ -f "$LAB/.rcon" ] || echo "RCON_PASS=$(openssl rand -hex 12)" > "$LAB/.rcon"
PASS=$(sed -n 's/^RCON_PASS=//p' "$LAB/.rcon")
cp "$LAB/jars/$JAR" "$DIR/pandacombat-server.jar"
echo "eula=true" > "$DIR/eula.txt"
[ -f "$DIR/server.properties" ] || sed "s/@RCON_PASS@/$PASS/" "$LAB/server.properties" > "$DIR/server.properties"
cp "$LAB"/../target/PandaCombat-*.jar "$DIR/plugins/PandaCombat.jar"
cp "$LAB/config.yml" "$DIR/plugins/PandaCombat/config.yml"
# MYSQL=1 points the server at the lab MariaDB container (credentials in lab/.mysql).
if [ "${MYSQL:-0}" = 1 ]; then
  . "$LAB/.mysql"
  perl -0pi -e "s/  type: sqlite\n/  type: mysql\n  mysql: {host: $MYSQL_HOST, port: $MYSQL_PORT, database: $MYSQL_DB, username: $MYSQL_USER, password: '$MYSQL_PASS', pool-size: 4, parameters: ''}\n/" "$DIR/plugins/PandaCombat/config.yml"
fi
if [ "$RUN" = run ]; then cp "$LAB/jars/PlaceholderAPI.jar" "$DIR/plugins/PlaceholderAPI.jar"; fi
# LabDelay (lab/labdelay/build.sh) holds chosen logins between prelogin and join.
cp "$LAB/jars/LabDelay.jar" "$DIR/plugins/LabDelay.jar"
rm -f "$DIR/labdelay.txt" "$DIR/labnokick.txt"
# WG=1 adds WorldGuard and WorldEdit (Paper only) for the worldguard step.
if [ "${WG:-0}" = 1 ]; then cp "$LAB/jars/WorldGuard.jar" "$LAB/jars/WorldEdit.jar" "$DIR/plugins/"; else rm -f "$DIR/plugins/WorldGuard.jar" "$DIR/plugins/WorldEdit.jar"; fi
cd "$DIR"
rm -f latest-run.log
nohup "$(brew --prefix openjdk@25)/bin/java" -Xms1G -Xmx2G -jar pandacombat-server.jar --nogui > latest-run.log 2>&1 &
echo $! > server.pid
