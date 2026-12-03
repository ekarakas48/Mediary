#!/usr/bin/env bash
set -euo pipefail
umask 077

cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.."
bash scripts/setup-live-demo.sh --start-only
demo_root=$(cd -- "${MEDIARY_DEMO_DIRECTORY:-$HOME/tmp/mediary-live-demo}" && pwd -P)
exec 9>"$demo_root/app-setup.lock"
flock -n 9 || { echo 'Demo application startup already running.' >&2; exit 1; }

export MYSQL_TEST_LOGIN_FILE="$demo_root/no-login-path"
admin=(mysql --defaults-file="$demo_root/admin.cnf" --protocol=SOCKET
    --socket="$demo_root/mysql.sock" --database=mediary_demo_db --batch --skip-column-names)
runtime="$demo_root/web"
mkdir -p -- "$runtime"
config="$runtime/demo-runtime.properties"
if [[ $(stat -c '%u:%a' "$runtime") != "$UID:700" ]]; then
    echo 'Demo runtime directory must be owned by the current user and have mode 700.' >&2
    exit 1
fi
for path in "$config" "$runtime/mediary.jar"; do
    if [[ -L $path ]] || { [[ -e $path ]] &&
        [[ ! -f $path || $(stat -c '%u:%a:%h' "$path") != "$UID:600:1" ]]; }; then
        echo 'Demo runtime files must be owner-only regular files.' >&2
        exit 1
    fi
done
if [[ ! -f $config ]]; then
    password=$(od -An -N24 -tx1 /dev/urandom | tr -d ' \n')
    cat > "$config" <<PROPERTIES
spring.application.name=mediary-demo
spring.datasource.url=jdbc:mysql://127.0.0.1:33318/mediary_demo_db?allowPublicKeyRetrieval=true&serverTimezone=UTC
spring.datasource.username=mediary_demo_app
spring.datasource.password=$password
spring.sql.init.mode=never
spring.thymeleaf.cache=false
PROPERTIES
    unset password
fi

password=$(sed -n 's/^spring.datasource.password=//p' "$config")
[[ $password =~ ^[a-f0-9]{48}$ ]]
"${admin[@]}" <<SQL
CREATE USER IF NOT EXISTS 'mediary_demo_app'@'127.0.0.1' IDENTIFIED BY '$password';
GRANT SELECT, INSERT, UPDATE, DELETE ON mediary_demo_db.* TO 'mediary_demo_app'@'127.0.0.1';
SQL
unset password

if ! systemctl --user is-active --quiet mediary-live-demo-app.service; then
    if [[ -n $(ss -Hltn 'sport = :8081') ]]; then
        echo 'Port 8081 is occupied. The demo application was not started.' >&2
        exit 1
    fi
    mvn -q -DskipTests package
    cp target/mediary-0.0.1-SNAPSHOT.jar "$runtime/mediary.jar"
    systemd-run --user --collect --quiet --unit=mediary-live-demo-app --property=Type=exec \
        --property="WorkingDirectory=$runtime" --property=After=mediary-live-demo-mysql.service \
        "$(command -v java)" -jar "$runtime/mediary.jar" \
        --spring.config.location=file:./demo-runtime.properties \
        --server.address=127.0.0.1 --server.port=8081 --spring.sql.init.mode=never \
        '--spring.datasource.url=jdbc:mysql://127.0.0.1:33318/mediary_demo_db?allowPublicKeyRetrieval=true&serverTimezone=UTC' \
        --spring.datasource.username=mediary_demo_app
fi

python3 -E scripts/provision-demo-accounts.py "$demo_root"
echo 'Demo application: http://127.0.0.1:8081/'
