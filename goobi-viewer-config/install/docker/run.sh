#!/bin/bash
set -e

VIEWER_UID=${VIEWER_UID:-1000}
VIEWER_GID=${VIEWER_GID:-1000}
groupmod -o -g "${VIEWER_GID}" ${USER}
usermod -o -u "${VIEWER_UID}" ${USER}

# generate ssh key for theme pulling if not present
if [ ! -f "${CATALINA_HOME}/.ssh/id_ed25519" ]; then
	mkdir -p -m 700 "${CATALINA_HOME}/.ssh"
	ssh-keygen -t ed25519 -N "" -f "${CATALINA_HOME}/.ssh/id_ed25519" -q
fi

rm -f /tmp/startup-succeeded

fail_startup() {
	echo "ERROR: $*" >&2
	exec sleep infinity
}

[ -z "$USE_SSL" ] && export USE_SSL="false"
[ -z "$DEV" ] && export DEV="false"
[ -z "$DB_HOST" ] && export DB_HOST="viewer-db"
[ -z "$DB_NAME" ] && export DB_NAME="viewer"
[ -z "$DB_USER" ] && export DB_USER="viewer"
[ -z "$DB_PORT" ] && export DB_PORT=3306
[ -z "$SOLR_HOST" ] && export SOLR_HOST="solr"
[ -z "$TOMCAT_SAMESITECOOKIES" ] && export TOMCAT_SAMESITECOOKIES="strict"
[ -z "$STOPWORDS_LANG" ] && export STOPWORDS_LANG="de"
[ -z "$VIEWER_DOMAIN" ] && export VIEWER_DOMAIN="localhost:8080"
[ -z "$THEME_NAME" ] && export THEME_NAME="reference"
[ -z "${VIEWER_BASE_PATH+x}" ] && export VIEWER_BASE_PATH="/viewer"

# Required env vars — validate before `set -u` so we get a clear message
# rather than an opaque "unbound variable" failure later.
if [[ -z "${DB_PASSWORD:-}" ]]; then
	fail_startup "DB_PASSWORD must be set (database password for user '${DB_USER}')"
fi

# /path/to/application -> path#to#application  (Tomcat nested-context convention)
# / (root)             -> ROOT
if [[ "$VIEWER_BASE_PATH" == "/" ]]; then
	WEBAPP_NAME="ROOT"
	VIEWER_BASE_PATH=""
elif ! [[ "$VIEWER_BASE_PATH" =~ ^(/[a-zA-Z0-9_-]+)+$ ]]; then
	echo "VIEWER_BASE_PATH invalid: '$VIEWER_BASE_PATH'"
	exit 1
else
	WEBAPP_NAME="${VIEWER_BASE_PATH#/}"
	WEBAPP_NAME="${WEBAPP_NAME//\//#}"
	VIEWER_BASE_PATH="${VIEWER_BASE_PATH#/}"
	# redirect to application path
	rm -rf "${CATALINA_HOME}/webapps/ROOT" && mkdir "${CATALINA_HOME}/webapps/ROOT" && echo "<% response.sendRedirect(\"/${VIEWER_BASE_PATH}/\"); %>" >"${CATALINA_HOME}/webapps/ROOT/index.jsp"
fi
WEBAPP_DIR="${CATALINA_HOME}/webapps/${WEBAPP_NAME}"

if [[ "$WEBAPP_NAME" != "viewer" && -d "${CATALINA_HOME}/webapps/viewer" && ! -d "$WEBAPP_DIR" ]]; then
	mv "${CATALINA_HOME}/webapps/viewer" "$WEBAPP_DIR"
fi

if [[ -z "${API_TOKEN:-}" ]]; then
	API_TOKEN="$(tr -dc 'A-Za-z0-9' </dev/urandom | head -c 32)"
	echo "No API Token specified, using random token as fallback."
fi
API_TOKEN_ESCAPED="$(printf '%s' "$API_TOKEN" | sed 's/[\\|&]/\\&/g')"
sed -i "/<webapi>/,/<\/webapi>/{/<authorization>/,/<\/authorization>/s|<token>[^<]*</token>|<token>${API_TOKEN_ESCAPED}</token>|}" "${WEBAPP_DIR}/WEB-INF/classes/config_viewer.xml"

set -u

cp "${CATALINA_HOME}/conf/context.xml.template" /tmp/
# Enable developer options (hot reloading for theme developers); off by default
if [[ "$DEV" == "true" ]]; then
	echo "[WARN] Developer options enabled. Don't use in production ('DEV'=false)"
	patch /tmp/context.xml.template </viewer-template/enable_dev_options.patch
fi

if [[ -n "${THEME_DIR-}" ]]; then
	echo "Configuring theme as tomcat preresource..."
	envsubst "\$THEME_DIR" </viewer-template/insert_theme_preresource.patch.template >/viewer-template/insert_theme_preresource.patch
	patch /tmp/context.xml.template </viewer-template/insert_theme_preresource.patch
fi

# Generate directory structure in case the viewer directory is bind mounted
mkdir -p /opt/digiverso/{logs,viewer/{abbyy,cmdi,deleted_mets,hotfolder,media,orig_lido,orig_denkxweb,success,ugc,alto,cms_media,error_mets,indexed_lido,mix,pdf,tei,updated_mets,cache,config,fulltext,indexed_mets,oai/token,ptif,themes,wc,bin}}

# adding config files if not present
cp -a --update=none /viewer-template/config/. /opt/digiverso/viewer/config/
chmod +x /opt/digiverso/viewer/config/script*.sh 2>/dev/null || true

echo "Setting database configuration from environment..."
envsubst "\$DB_HOST \$DB_PORT \$DB_NAME \$DB_USER \$DB_PASSWORD" <"${CATALINA_HOME}/conf/viewer.xml.template" >"${CATALINA_HOME}/conf/Catalina/localhost/${WEBAPP_NAME}.xml"
envsubst "\$TOMCAT_SAMESITECOOKIES" </tmp/context.xml.template >"${CATALINA_HOME}/conf/context.xml"

if ! [[ -v SOLR_URL ]]; then
	export SOLR_URL="http://${SOLR_HOST}:8983/solr/current"
fi

echo "Setting SOLR URL from environment..."
sed -i "s#<solr>[^<]*</solr>#<solr>${SOLR_URL}</solr>#" "${WEBAPP_DIR}/WEB-INF/classes/config_viewer.xml"
sed -i "s#<solrUrl>[^<]*</solrUrl>#<solrUrl>${SOLR_URL}</solrUrl>#" "${WEBAPP_DIR}/WEB-INF/classes/config_oai.xml"

# Create stopwords file from env var
echo "Generating stopwords file"
IFS=',' read -r -a parts <<<"$STOPWORDS_LANG"
shopt -s nullglob
OUTPUT_FILE="/opt/digiverso/viewer/config/stopwords.txt"
echo "" >$OUTPUT_FILE
for part in "${parts[@]}"; do
	part=$(echo "$part" | xargs) # trim whitespace
	file="/stopwords/stopwords_${part}.txt"
	[[ -f "$file" ]] && cat "$file" >>"$OUTPUT_FILE"
done

if [[ -n "$THEME_NAME" && -n "${THEME_DIR-}" ]]; then
	echo "Setting theme to '${THEME_NAME}'"
	THEME_WEBCONTENT_DIR="/opt/digiverso/viewer/themes/${THEME_DIR}/WebContent"
	sed -i '/^[[:space:]]*<rootPath>.*<\/rootPath>[[:space:]]*$/d' "${WEBAPP_DIR}/WEB-INF/classes/config_viewer.xml"
	sed -i 's|mainTheme="[^"]*" discriminatorField="">|mainTheme="'"${THEME_NAME}"'" discriminatorField="">\
          <rootPath>'"${THEME_WEBCONTENT_DIR}/resources/themes"'</rootPath>|' "${WEBAPP_DIR}/WEB-INF/classes/config_viewer.xml"
	[ -f "${THEME_WEBCONTENT_DIR}/WEB-INF/web.xml" ] && cp "${THEME_WEBCONTENT_DIR}/WEB-INF/web.xml" "${WEBAPP_DIR}/WEB-INF/web.xml"
	[ -f "${THEME_WEBCONTENT_DIR}/WEB-INF/beans.xml" ] && cp "${THEME_WEBCONTENT_DIR}/WEB-INF/beans.xml" "${WEBAPP_DIR}/WEB-INF/beans.xml"
elif [[ -n "$THEME_NAME" ]]; then
	echo "Setting theme to '${THEME_NAME}'"
	sed -i 's/mainTheme="[^"]*"/mainTheme="'"${THEME_NAME}"'"/' "${WEBAPP_DIR}/WEB-INF/classes/config_viewer.xml"
fi

echo "Setting viewer urls from environment..."
PATH_SUFFIX="${VIEWER_BASE_PATH:+/${VIEWER_BASE_PATH}}"
if [[ "$USE_SSL" == "true" ]]; then
	FRONTEND_URL="https://${VIEWER_DOMAIN}${PATH_SUFFIX}"
else
	FRONTEND_URL="http://${VIEWER_DOMAIN}${PATH_SUFFIX}"
fi

CLASSES_DIR="${WEBAPP_DIR}/WEB-INF/classes"
BACKEND_URL="http://localhost:8080${PATH_SUFFIX}"

sed -i "s#http://localhost:8080/viewer#${FRONTEND_URL}#g" "${CLASSES_DIR}/config_viewer.xml" "${CLASSES_DIR}/config_oai.xml"

# These three config_oai.xml keys are not handed out but fetched by the viewer from
# itself over HTTP, so they have to stay container-internal
for key in documentResolverUrl harvestUrl restApiUrl; do
	sed -i "s#<${key}>${FRONTEND_URL}#<${key}>${BACKEND_URL}#" "${CLASSES_DIR}/config_oai.xml"
done

export MYSQL_PWD=${DB_PASSWORD}
while ! mysql -h "${DB_HOST}" -u "${DB_USER}" -P "${DB_PORT}" -e "SELECT 1" >/dev/null 2>&1; do
	echo "Waiting for database to boot..."
	sleep 2
done

echo "Updating file ownership..."
# this will cause less disk access than `chown -R`
find "${CATALINA_HOME}" /opt/digiverso/viewer/ /opt/digiverso/logs/ \! -user ${USER} \( -exec chown ${USER}:${USER} '{}' + -o -true \)

NO_SECRETS=(env -u DB_PASSWORD -u MYSQL_PWD -u API_TOKEN -u VIEWER_USERPASS)

# No initial user password given
if [[ -z "${VIEWER_USERPASS-}" ]]; then
	echo "Starting application server..."
	# Record the resolved webapp path so healthcheck.sh knows what to request.
	printf '%s' "${VIEWER_BASE_PATH}" >/tmp/startup-succeeded
	exec "${NO_SECRETS[@]}" gosu ${USER} catalina.sh run
fi

VIEWER_USERMAIL="${VIEWER_USERMAIL:-goobi@intranda.com}"
EMAIL_SQL="${VIEWER_USERMAIL//\'/\'\'}"
run_sql() { mysql -h "${DB_HOST}" -u "${DB_USER}" -P "${DB_PORT}" "${DB_NAME}" -B -N -e "$1"; }

# Initialize DB to insert the initial user into the db
if [[ -z "$(run_sql "SHOW TABLES LIKE 'viewer_users'")" ]]; then
	echo "Initializing database..."
	"${NO_SECRETS[@]}" gosu ${USER} catalina.sh run >/dev/null 2>&1 &
	TOMCAT_PID=$!
	until [[ -n "$(run_sql "SHOW TABLES LIKE 'viewer_users'")" ]]; do
		echo "Waiting for schema initialization..."
		sleep 5
	done
	sleep 3 # grace period for remaining migrations after viewer_users appears
	echo "Stopping bootstrap Tomcat..."
	kill -TERM "$TOMCAT_PID"
	wait "$TOMCAT_PID" 2>/dev/null || true
fi

STORED_HASH=$(run_sql "SELECT password_hash FROM viewer_users WHERE email = '${EMAIL_SQL}'")

# Insert / Update initial user
if [[ -n "$STORED_HASH" ]]; then
	STORED_2B="${STORED_HASH/#\$2a\$/\$2b\$}"
	if [[ "$(mkpasswd -m bcrypt -S "$STORED_2B" -s <<<"$VIEWER_USERPASS" 2>/dev/null)" != "$STORED_2B" ]]; then
		NEW_HASH=$(mkpasswd -m bcrypt -R 10 -s <<<"$VIEWER_USERPASS" | sed 's/^\$2[yb]\$/\$2a\$/')
		run_sql "UPDATE viewer_users SET password_hash = '${NEW_HASH}' WHERE email = '${EMAIL_SQL}'"
	fi
else
	NEW_HASH=$(mkpasswd -m bcrypt -R 10 -s <<<"$VIEWER_USERPASS" | sed 's/^\$2[yb]\$/\$2a\$/')
	run_sql "INSERT INTO viewer_users (email, active, superuser, password_hash, agreed_to_terms_of_use) VALUES ('${EMAIL_SQL}', 1, 1, '${NEW_HASH}', 1)"
fi
unset STORED_HASH STORED_2B NEW_HASH EMAIL_SQL

# Finally, start application
echo "Starting application server..."
# Record the resolved webapp path so healthcheck.sh knows what to request.
printf '%s' "${VIEWER_BASE_PATH}" >/tmp/startup-succeeded
exec "${NO_SECRETS[@]}" gosu ${USER} catalina.sh run
