#!/bin/bash
# Deploys services/api to the barryflood.com cPanel account. Run by .cpanel.yml from the
# cPanel Git checkout. Secrets stay in $APP/.env, which this script never touches.
set -euo pipefail

SRC="$(cd "$(dirname "$0")/../.." && pwd)/services/api"
APP=/home/barryfloodcom/migrane-api
DOCROOT=/home/barryfloodcom/public_html/migrane-api/public
PHP=/opt/cpanel/ea-php84/root/usr/bin/php
COMPOSER=/opt/cpanel/composer/bin/composer
LOG="$APP/storage/logs/deploy.log"

mkdir -p "$APP" "$DOCROOT"
rsync -a --delete --exclude .env --exclude /storage --exclude /vendor --exclude /public "$SRC/" "$APP/"
mkdir -p "$APP/storage/app" "$APP/storage/framework/cache" "$APP/storage/framework/sessions" "$APP/storage/framework/views" "$APP/storage/logs" "$APP/bootstrap/cache"
exec >>"$LOG" 2>&1
echo "=== deploy $(date -u +%FT%TZ) ==="

cd "$APP"
COMPOSER_HOME="$HOME/.composer" "$PHP" "$COMPOSER" install --no-dev --optimize-autoloader --no-interaction --no-progress
"$PHP" artisan migrate --force
"$PHP" artisan config:cache
"$PHP" artisan route:cache
"$PHP" artisan view:cache

rsync -a --delete --exclude index.php --exclude .htaccess "$SRC/public/" "$DOCROOT/"
cp "$(dirname "$0")/index.php" "$DOCROOT/index.php"
cp "$(dirname "$0")/.htaccess" "$DOCROOT/.htaccess"
echo "=== ok ==="
