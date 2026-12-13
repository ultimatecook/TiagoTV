#!/bin/bash
# TiagoTV desde una Mac, por Wi-Fi: instala o actualiza las apps del proyector
# y escribe la cuenta de 71460 TV, para no tipearla con el mando.
#
#   bash mac.sh                               instala o actualiza (y escribe
#                                             la cuenta de TiagoTV en la Mac)
#   bash mac.sh SERVIDOR USUARIO CLAVE        además borra lo guardado en
#                                             71460 TV y escribe esa cuenta
#   bash mac.sh SERVIDOR USUARIO CLAVE nord   y 71460 TV sale a internet por
#                                             NordVPN (para un proveedor que
#                                             rechaza la red de casa)
#
# La cuenta solo se usa para probarla contra su servidor y para escribirla en
# el proyector: no se guarda en la Mac ni aparece en lo que imprime. Si su
# servidor no la deja entrar, prueba la que tiene guardada TiagoTV en la Mac
# (~/.iptvnator, de esta sesión o de otra) y, si esa entra, escribe esa.
#
# Con «nord» pide una vez el usuario y la contraseña de servicio de NordVPN
# (Nord Account > NordVPN > Configurar NordVPN manualmente; no son el mail y
# la contraseña de la cuenta), los guarda en ~/.tiagotv-nord (solo para el
# dueño de la Mac), prueba la cuenta por los servidores de Nord en España y
# le pasa al proyector los datos y el servidor que funcionó.
#
# Al terminar, todo lo que imprimió queda copiado para pegárselo a Claude.
#
# PROYECTOR=192.168.1.50 bash mac.sh ...   va directo a esa dirección.

BASE="${TIAGOTV_BASE:-https://github.com/ultimatecook/tiagotv/raw/m2e}"
TV=com.tiagotv.androidtv
HOME_APP=com.tiago.proyector
MARKERS="$HOME_APP $TV com.lc.appstore"
SERVER="${1:-}"
ACCOUNT="${2:-}"
SECRET="${3:-}"
NORD="${4:-}"
# Como pregunta TiagoTV en la Mac (y 71460 TV desde la 0.1.8): hay paneles
# que solo dejan entrar a reproductores de IPTV.
PLAYER_UA='VLC/3.0.18 LibVLC/3.0.18'
NORD_KEPT="$HOME/.tiagotv-nord"
NORD_API="${NORD_API:-https://api.nordvpn.com}"
NORD_USER=''
NORD_PASS=''
NORD_HOST=''
ADB="${ADB:-}"
SERIAL="${PROYECTOR:-}"
PAGE_WAIT="${PAGE_WAIT:-15}"
WHY=''
FAILED=0

WORK=$(mktemp -d "${TMPDIR:-/tmp}/tiagotv.XXXXXX") || exit 1
trap 'rm -rf "$WORK"' EXIT

say() { printf '%s\n' "$*"; }
step() { printf '\n== %s\n' "$*"; }
# adb lee la entrada: sin esto se comería la de un bucle.
adb_() { "$ADB" "$@" < /dev/null; }
dev() { adb_ -s "$SERIAL" "$@"; }
prop() { dev shell getprop "$1" 2> /dev/null | tr -d '\r'; }

# ---------------------------------------------------------------- el servidor

provider_url() {
    case "$SERVER" in
        http://* | https://*) printf '%s' "${SERVER%/}" ;;
        *) printf 'http://%s' "${SERVER%/}" ;;
    esac
}

# Pide la cuenta al servidor: deja la respuesta en $1 y devuelve el código.
fetch_account() {
    local body="$1"
    shift
    curl -sS -L --max-redirs 5 -m 15 -A "$PLAYER_UA" -o "$body" -w '%{http_code}' "$@" -G \
        --data-urlencode "username=$ACCOUNT" --data-urlencode "password=$SECRET" \
        "$(provider_url)/player_api.php" 2> /dev/null
}

# $1 = quién pregunta; el resto, opciones de curl. Deja RESULT: entra,
# rechazada, nord (Nord no aceptó sus datos), error o nada.
ask_provider() {
    local title="$1" body="$WORK/respuesta" code text
    shift
    code=$(fetch_account "$body" "$@")
    RESULT=error
    case "$code" in
        '' | 000)
            RESULT=nada
            say "  $title: no contesta"
            ;;
        200)
            if grep -Eq '"auth" *: *"?1' "$body" 2> /dev/null; then
                RESULT=entra
                say "  $title: entra, cuenta aceptada"
            elif grep -Eq '"auth" *: *"?0' "$body" 2> /dev/null; then
                RESULT=rechazada
                say "  $title: contesta, pero no acepta el usuario o la clave"
            else
                say "  $title: contesta 200"
            fi
            ;;
        407)
            RESULT=nord
            say "  $title: NordVPN no aceptó el usuario o la contraseña de servicio"
            ;;
        *)
            text=$(tr -d '\r' < "$body" 2> /dev/null | sed -e 's/<[^>]*>/ /g' | tr -s ' \t\n' ' ' | sed -e 's/^ //' -e 's/ $//' | cut -c1-100)
            if printf '%s' "$text" | grep -Fq -e "$ACCOUNT" -e "$SECRET" -e 'username=' -e 'password='; then
                text=''
            fi
            say "  $title: error $code${text:+ «$text»}"
            ;;
    esac
    # La respuesta buena trae la cuenta adentro: no se queda en el disco.
    rm -f "$body"
}

check_provider() {
    step "El servidor de la cuenta"
    ask_provider "Directo, por tu internet"
}

# ------------------------------------------------------- TiagoTV en la Mac

# La cuenta que usa TiagoTV en la Mac, en esta sesión o en otra si se puede
# leer: deja DESK_SERVER, DESK_USER y DESK_PASS. Prefiere la del usuario que
# se pasó; si no, la última usada. Lee una copia que se borra enseguida y
# no imprime nada.
desktop_account() {
    local db kind server user pass url sep
    # Un separador que no es espacio: con un tab, las columnas vacías se juntan.
    sep=$(printf '\037')
    DESK_SERVER=''
    DESK_USER=''
    DESK_PASS=''
    if ! command -v sqlite3 > /dev/null 2>&1; then
        return 1
    fi
    for db in "$HOME/.iptvnator/databases/iptvnator.db" /Users/*/.iptvnator/databases/iptvnator.db; do
        if [ ! -r "$db" ]; then
            continue
        fi
        rm -f "$WORK"/tv.db*
        cp "$db" "$WORK/tv.db" 2> /dev/null || continue
        if [ -r "$db-wal" ]; then
            cp "$db-wal" "$WORK/tv.db-wal" 2> /dev/null
        fi
        sqlite3 -batch -noheader -separator "$sep" "$WORK/tv.db" \
            "select type, coalesce(serverUrl, ''), coalesce(username, ''), coalesce(password, ''), coalesce(url, '') from playlists where type in ('xtream', 'm3u-url') order by coalesce(last_usage, '') desc;" \
            > "$WORK/tv.rows" 2> /dev/null
        rm -f "$WORK"/tv.db*
        while IFS="$sep" read -r kind server user pass url; do
            if [ "$kind" = m3u-url ]; then
                case "$url" in
                    http://*/get.php\?* | https://*/get.php\?*) ;;
                    *) continue ;;
                esac
                server="${url%%/get.php*}"
                user=$(printf '%s' "$url" | sed -n 's/.*[?&]username=\([^&]*\).*/\1/p')
                pass=$(printf '%s' "$url" | sed -n 's/.*[?&]password=\([^&]*\).*/\1/p')
            fi
            if [ -z "$server" ] || [ -z "$user" ] || [ -z "$pass" ]; then
                continue
            fi
            if [ -z "$DESK_SERVER" ] || { [ "$user" = "$ACCOUNT" ] && [ "$DESK_USER" != "$ACCOUNT" ]; }; then
                DESK_SERVER="${server%/}"
                DESK_USER="$user"
                DESK_PASS="$pass"
            fi
        done < "$WORK/tv.rows"
        rm -f "$WORK/tv.rows"
    done
    [ -n "$DESK_SERVER" ]
}

# Prueba la cuenta de TiagoTV en la Mac; si entra, es la que se escribe en
# el proyector.
try_desktop() {
    local server="$SERVER" account="$ACCOUNT" secret="$SECRET" which
    if [ -n "$SERVER" ] && [ "$DESK_SERVER" = "$(provider_url)" ] && [ "$DESK_USER" = "$ACCOUNT" ] && [ "$DESK_PASS" = "$SECRET" ]; then
        say "  TiagoTV en la Mac tiene esta misma cuenta, con este mismo servidor."
        return 1
    fi
    if [ -z "$SERVER" ]; then
        step "El servidor de la cuenta"
        which="su cuenta"
    elif [ "$DESK_USER" = "$ACCOUNT" ]; then
        which="el mismo usuario"
    else
        which="otro usuario"
    fi
    SERVER="$DESK_SERVER"
    ACCOUNT="$DESK_USER"
    SECRET="$DESK_PASS"
    ask_provider "Como TiagoTV en la Mac ($which, servidor ${DESK_SERVER#*://})"
    if [ "$RESULT" = entra ]; then
        say "  → Escribo en el proyector la cuenta de TiagoTV de la Mac."
        return 0
    fi
    if [ -n "$server" ]; then
        SERVER="$server"
        ACCOUNT="$account"
        SECRET="$secret"
    fi
    return 1
}

# ------------------------------------------------------------------- NordVPN

# Tira lo que ya estaba escrito antes de preguntar: el Enter de más al pegar
# el comando.
drain_input() {
    local junk
    while IFS= read -r -t 1 junk; do
        :
    done
}

# Lee una línea de la terminal, sin espacios; si llega vacía, pregunta otra vez.
ask_line() {
    local answer='' tries=0
    while [ -z "$answer" ] && [ $tries -lt 3 ]; do
        say "$1"
        IFS= read -r answer || break
        answer=$(printf '%s' "$answer" | tr -d ' \t\r\n')
        tries=$((tries + 1))
    done
    printf '%s' "$answer" > "$WORK/linea"
}

nord_credentials() {
    if [ -f "$NORD_KEPT" ]; then
        NORD_USER=$(sed -n 1p "$NORD_KEPT")
        NORD_PASS=$(sed -n 2p "$NORD_KEPT")
    fi
    if [ -z "$NORD_USER" ] || [ -z "$NORD_PASS" ]; then
        say ""
        say "Necesito el usuario y la contraseña de SERVICIO de NordVPN: letras y números,"
        say "no tu mail. Están en nordaccount.com > NordVPN > Configurar NordVPN manualmente."
        drain_input
        ask_line ">>> Pegá el USUARIO de servicio (Cmd + V) y dale Enter:"
        NORD_USER=$(cat "$WORK/linea")
        ask_line ">>> Pegá la CONTRASEÑA de servicio (Cmd + V) y dale Enter:"
        NORD_PASS=$(cat "$WORK/linea")
        rm -f "$WORK/linea"
    fi
    case "$NORD_USER" in
        *@*)
            say "Eso es tu mail, no el usuario de servicio. Pegá el comando otra vez."
            rm -f "$NORD_KEPT"
            return 1
            ;;
    esac
    if [ -z "$NORD_USER" ] || [ -z "$NORD_PASS" ]; then
        say "No me llegó el usuario o la contraseña de servicio. Pegá el comando otra vez."
        rm -f "$NORD_KEPT"
        return 1
    fi
    if printf '%s%s' "$NORD_USER" "$NORD_PASS" | grep -q '[^A-Za-z0-9._-]'; then
        say "El usuario o la contraseña de servicio no se pegaron bien. Pegá el comando otra vez."
        rm -f "$NORD_KEPT"
        return 1
    fi
    if [ "$NORD_USER" = "$NORD_PASS" ]; then
        say "Pegaste lo mismo dos veces. Pegá el comando otra vez."
        rm -f "$NORD_KEPT"
        return 1
    fi
    (
        umask 077
        printf '%s\n%s\n' "$NORD_USER" "$NORD_PASS" > "$NORD_KEPT"
    )
}

# Los proxys https de Nord: «nombre IP país» por línea, España primero y
# después países cercanos, por si el proveedor rechaza los de España.
nord_hosts() {
    local entry country name
    for entry in 202:España 172:Portugal 74:Francia 153:Países_Bajos 81:Alemania; do
        country="${entry%%:*}"
        name="${entry#*:}"
        curl -sS -m 12 -g "$NORD_API/v1/servers/recommendations?filters[servers_technologies][identifier]=proxy_ssl&filters[country_id]=$country&limit=2" 2> /dev/null \
            | tr ',{}' '\n\n\n' | grep -E '^"(hostname|station)" *:' | tr -d '" ' \
            | awk -F: -v c="$name" '$1 == "station" {ip = $2} $1 == "hostname" {h = $2} h != "" && ip != "" {print h, ip, c; h = ""; ip = ""}' \
            | grep -E '^[a-z0-9-]+\.nordvpn\.com [0-9.]+ '
    done
}

# Opciones de curl para salir por el proxy de Nord $1 (IP $2). Su
# certificado es para *.proxy.nordvpn.com: se le habla con ese nombre y su
# IP. La contraseña va en un archivo, no en la línea de comandos.
nord_via() {
    local name="${1%%.*}.proxy.nordvpn.com"
    printf 'proxy-user = "%s:%s"\n' "$NORD_USER" "$NORD_PASS" > "$WORK/nord.cfg"
    # --noproxy '': ni una excepción del sistema (no_proxy) se salta a Nord.
    NORD_OPTS=(-K "$WORK/nord.cfg" --noproxy '' -x "https://$name:89" --resolve "$name:89:$2")
    if [ -n "${NORD_CACERT:-}" ]; then
        NORD_OPTS+=(--proxy-cacert "$NORD_CACERT")
    fi
}

# Cómo es el cifrado del proxy de Nord $1, visto desde la Mac: si acepta
# TLS 1.2 (el máximo de Android 6) y quién firma su certificado.
nord_tls() {
    local out proto issuer names
    if ! command -v openssl > /dev/null 2>&1; then
        return 0
    fi
    out=$(openssl s_client -connect "${NORD_TLS_ADDR:-$1:89}" -servername "$1" -tls1_2 -showcerts < /dev/null 2>&1 | head -200)
    proto=$(printf '%s\n' "$out" | sed -n 's/^ *Protocol *: *//p' | head -1)
    issuer=$(printf '%s\n' "$out" | sed -n 's/^ *[0-9]* *i: *//p' | tail -1 | cut -c1-120)
    names=$(printf '%s\n' "$out" | sed -n '/BEGIN CERTIFICATE/,/END CERTIFICATE/p;/END CERTIFICATE/q' \
        | openssl x509 -noout -text 2> /dev/null | grep -E '^ *Subject:|DNS:' | grep -oE '(CN ?= ?[^,/]+|DNS:[^,]+)' | tr -d ' ' | sort -u | tr '\n' ' ' | cut -c1-160)
    say "  Cifrado de $1 con TLS 1.2: ${proto:-no acepta}; certificado de: ${issuer:-?}"
    say "  Nombres del certificado: ${names:-?}"
}

nord_setup() {
    local host ip country first='' lastcountry='' tries=0
    step "NordVPN"
    nord_credentials || return 1
    if ! curl -V 2> /dev/null | grep -q 'HTTPS-proxy'; then
        say "  (esta Mac no puede probar Nord: lo pruebo en el proyector)"
    fi
    while read -r host ip country; do
        if [ -z "$host" ]; then
            continue
        fi
        if [ -z "$first" ]; then
            first="$host"
            nord_tls "$host"
        fi
        # Uno por país alcanza, salvo que no conteste.
        if [ "$country" = "$lastcountry" ] && [ "$RESULT" != nada ]; then
            continue
        fi
        lastcountry="$country"
        nord_via "$host" "$ip"
        ask_provider "Por NordVPN $(printf '%s' "$country" | tr '_' ' ') ($host)" "${NORD_OPTS[@]}" < /dev/null
        rm -f "$WORK/nord.cfg"
        case "$RESULT" in
            entra)
                NORD_HOST="$host"
                say "  → La cuenta entra por NordVPN $(printf '%s' "$country" | tr '_' ' '): pongo ese servidor en el proyector."
                return 0
                ;;
            nord)
                rm -f "$NORD_KEPT"
                say "Pegá el comando otra vez y pegá bien el usuario y la contraseña de SERVICIO."
                return 1
                ;;
        esac
        tries=$((tries + 1))
        if [ $tries -ge 8 ]; then
            break
        fi
    done < <(nord_hosts)
    NORD_HOST="$first"
    if [ -z "$first" ]; then
        say "  No pude bajar la lista de servidores de NordVPN: lo pruebo en el proyector."
        return 0
    fi
    say "  → La cuenta no entró por NordVPN en ningún país probado."
    FAILED=1
}

# ------------------------------------------------------------------------ adb

get_adb() {
    local mine="$HOME/Downloads/platform-tools/adb" os=darwin
    if [ -n "$ADB" ] && [ -x "$ADB" ]; then
        return 0
    fi
    if [ -x "$mine" ]; then
        ADB="$mine"
        return 0
    fi
    if command -v adb > /dev/null 2>&1; then
        ADB=$(command -v adb)
        return 0
    fi
    if [ "$(uname -s)" = Linux ]; then
        os=linux
    fi
    say "Bajo adb, el programa que habla con el proyector (17 MB, una sola vez)..."
    mkdir -p "$HOME/Downloads" \
        && curl -fsSL -o "$WORK/adb.zip" "https://dl.google.com/android/repository/platform-tools-latest-$os.zip" \
        && unzip -oq "$WORK/adb.zip" -d "$HOME/Downloads" \
        && [ -x "$mine" ] || return 1
    ADB="$mine"
}

# ---------------------------------------------------------------- el proyector

mac_ip() {
    local name ip
    for name in $(route -n get default 2> /dev/null | awk '/interface:/ {print $2}') en0 en1 en2; do
        ip=$(ipconfig getifaddr "$name" 2> /dev/null)
        if [ -n "$ip" ]; then
            printf '%s' "$ip"
            return 0
        fi
    done
    return 1
}

# Los equipos de la red $1.x que tienen abierto el puerto de adb.
scan() {
    local i opts='-w 1'
    if [ "$(uname -s)" = Darwin ]; then
        opts='-G 1 -w 1'
    fi
    for i in $(seq 1 254); do
        (nc -z $opts "$1.$i" 5555 > /dev/null 2>&1 && echo "$1.$i") &
        if [ $((i % 64)) -eq 0 ]; then
            wait
        fi
    done
    wait
}

state_of() { adb_ devices 2> /dev/null | tr -d '\r' | awk -v d="$1" '$1 == d {print $2}'; }

# Espera a que $1 deje pasar a esta Mac: la primera vez el proyector pregunta.
authorize() {
    local state tries=0 quiet=0 told=0
    while [ $tries -lt 60 ]; do
        state=$(state_of "$1")
        case "$state" in
            device) return 0 ;;
            unauthorized)
                if [ $told -eq 0 ]; then
                    told=1
                    say ""
                    say ">>> MIRÁ EL PROYECTOR: pregunta si permitís la depuración."
                    say ">>> Con el mando marcá «Permitir siempre» y pulsá Aceptar. Te espero..."
                fi
                ;;
            *)
                quiet=$((quiet + 1))
                if [ $quiet -gt 8 ]; then
                    return 1
                fi
                adb_ connect "$1" > /dev/null 2>&1
                ;;
        esac
        sleep 2
        tries=$((tries + 1))
    done
    WHY=permiso
    return 1
}

is_projector() {
    local list marker
    list=$(adb_ -s "$1" shell pm list packages 2> /dev/null | tr -d '\r')
    for marker in $MARKERS; do
        if printf '%s\n' "$list" | grep -qx "package:$marker"; then
            return 0
        fi
    done
    return 1
}

find_projector() {
    local ip net hosts host
    if [ -n "$SERIAL" ]; then
        case "$SERIAL" in
            *:*) adb_ connect "$SERIAL" > /dev/null 2>&1 ;;
            *.*.*.*)
                SERIAL="$SERIAL:5555"
                adb_ connect "$SERIAL" > /dev/null 2>&1
                ;;
        esac
        WHY=directo
        authorize "$SERIAL"
        return
    fi
    ip=$(mac_ip) || {
        WHY=sin-red
        return 1
    }
    net="${ip%.*}"
    say "Busco el proyector en la red $net.x (unos segundos)..."
    hosts=$(scan "$net")
    WHY="nadie:$net"
    for host in $hosts; do
        if [ "$host" = "$ip" ]; then
            continue
        fi
        WHY="otro:$net"
        adb_ connect "$host:5555" > /dev/null 2>&1
        if authorize "$host:5555" && is_projector "$host:5555"; then
            SERIAL="$host:5555"
            return 0
        fi
        if [ "$WHY" = permiso ]; then
            return 1
        fi
    done
    return 1
}

not_found() {
    say ""
    case "$WHY" in
        sin-red) say "NO SEGUÍ: la Mac no está conectada al Wi-Fi." ;;
        permiso)
            say "NO SEGUÍ: el proyector no dio el permiso."
            say "Pegá el comando otra vez y aceptá el cartel que sale en el proyector."
            ;;
        directo) say "NO SEGUÍ: $SERIAL no contesta." ;;
        *)
            say "NO ENCONTRÉ EL PROYECTOR en la red ${WHY#*:}.x"
            say "1. Fijate que esté encendido y en el mismo Wi-Fi que la Mac."
            say "2. Si la Mac preguntó si Terminal puede buscar equipos en la red local, poné Permitir."
            say "3. Pegá el comando otra vez."
            say "Si sigue igual: en el proyector, TiagoTV Inicio > Herramientas, y mandale una foto a Claude."
            ;;
    esac
}

# ------------------------------------------------------------------- las apps

installed() { dev shell dumpsys package "$1" 2> /dev/null | tr -d '\r' | sed -n "s/.*$2=\([^ ]*\).*/\1/p" | head -1; }

sha256() {
    if command -v shasum > /dev/null 2>&1; then
        shasum -a 256 "$1" | awk '{print $1}'
    else
        sha256sum "$1" | awk '{print $1}'
    fi
}

# versiones.txt: paquete|versionCode|versión|archivo|sha256|nombre
update_apps() {
    local pkg code name file sum label have out
    if ! curl -fsSL -o "$WORK/versiones.txt" "$BASE/versiones.txt"; then
        say "No pude bajar la lista de versiones: revisá internet en la Mac."
        FAILED=1
        return 1
    fi
    while IFS='|' read -r pkg code name file sum label || [ -n "$pkg" ]; do
        label=$(printf '%s' "$label" | tr -d '\r')
        case "$pkg" in '' | *[!A-Za-z0-9._]*) continue ;; esac
        case "$file" in '' | */* | .*) continue ;; esac
        have=$(installed "$pkg" versionCode)
        if [ -z "$have" ] && [ "$pkg" != "$TV" ]; then
            continue
        fi
        if [ -n "$have" ] && [ "$have" -ge "$code" ] 2> /dev/null; then
            say "$label $name: ya está puesta."
            continue
        fi
        say "$label $name: la bajo y la instalo..."
        if ! curl -fsSL -o "$WORK/$file" "$BASE/$file"; then
            say "  no la pude bajar."
            FAILED=1
            continue
        fi
        if [ "$(sha256 "$WORK/$file")" != "$sum" ]; then
            say "  el archivo llegó mal, no lo instalo."
            FAILED=1
            continue
        fi
        out=$(dev install -r "$WORK/$file" 2>&1 | tr -d '\r')
        if printf '%s' "$out" | grep -q Success; then
            say "  instalada."
        else
            say "  no se instaló: $(printf '%s' "$out" | tail -1)"
            FAILED=1
        fi
    done < "$WORK/versiones.txt"
}

# ------------------------------------------------------------------ la cuenta

# Para el shell del proyector; «input text» lee %s como un espacio.
type_text() {
    local text
    text=$(printf '%s' "$1" | sed -e "s/'/'\\\\''/g" -e 's/ /%s/g')
    dev shell "input text '$text'"
}

in_front() { dev shell dumpsys window windows 2> /dev/null | grep -E 'mCurrentFocus|mFocusedApp' | grep -q "$TV/"; }

enter_account() {
    local text tries=0
    say "Abro 71460 TV y escribo la cuenta. No toques el mando..."
    dev shell am force-stop "$TV" > /dev/null 2>&1
    dev shell pm clear "$TV" > /dev/null 2>&1
    if [ -n "$NORD_USER" ]; then
        nord_on || return 1
    fi
    dev shell input keyevent 224 > /dev/null 2>&1
    dev shell am start -n "$TV/.MainActivity" > /dev/null 2>&1
    until in_front; do
        tries=$((tries + 1))
        if [ $tries -gt 15 ]; then
            say "71460 TV no se abrió en el proyector."
            FAILED=1
            return 1
        fi
        sleep 2
    done
    sleep "$PAGE_WAIT"
    for text in "$SERVER" "$ACCOUNT" "$SECRET"; do
        type_text "$text"
        sleep 1
        dev shell input keyevent 66
        sleep 1
    done
    say "Escrita. El proyector la está probando..."
    sleep 15
}

# Le pasa a 71460 TV los datos de Nord (solo adb puede: ExitReceiver).
nord_on() {
    local answer
    answer=$(dev shell am broadcast -n "$TV/.ExitReceiver" -a com.tiagotv.androidtv.NORD \
        --es user "$NORD_USER" --es pass "$NORD_PASS" --es host "$NORD_HOST" 2>&1 | tr -d '\r')
    case "$answer" in
        *"prueba: falla"*)
            say "NordVPN puesto en 71460 TV, PERO desde el proyector no conecta:"
            say "  $(printf '%s' "$answer" | sed -n 's/.*data="\(.*\)".*/\1/p')"
            FAILED=1
            ;;
        *"nord: on"*)
            say "NordVPN puesto en 71460 TV: $(printf '%s' "$answer" | sed -n 's/.*data="nord: on \(.*\)".*/\1/p')"
            ;;
        *)
            say "71460 TV no aceptó NordVPN: ¿quedó la versión 0.1.5?"
            FAILED=1
            return 1
            ;;
    esac
}

snapshot() {
    local shot="$HOME/Desktop/proyector.png"
    if [ ! -d "$HOME/Desktop" ]; then
        return 0
    fi
    adb_ -s "$SERIAL" exec-out screencap -p > "$shot" 2> /dev/null
    if [ "$(wc -c < "$shot" 2> /dev/null | tr -d ' ')" -gt 1000 ] 2> /dev/null; then
        say "Dejé una foto de la pantalla del proyector en el Escritorio: proyector.png"
        if command -v open > /dev/null 2>&1; then
            open "$shot" 2> /dev/null
        fi
    else
        rm -f "$shot"
    fi
}

report() {
    local theirs mine gap
    step "Datos del proyector"
    say "$(prop ro.product.model) · Android $(prop ro.build.version.release) · $SERIAL"
    say "71460 TV $(installed "$TV" versionName) · TiagoTV Inicio $(installed "$HOME_APP" versionName)"
    theirs=$(dev shell date +%s 2> /dev/null | tr -dc '0-9')
    mine=$(date +%s)
    if [ -n "$theirs" ]; then
        gap=$((theirs - mine))
        if [ $gap -lt 0 ]; then
            gap=$((0 - gap))
        fi
        if [ $gap -gt 3600 ]; then
            say "OJO: la fecha del proyector está mal: $(dev shell date 2> /dev/null | tr -d '\r')"
            say "Con la fecha mal fallan las conexiones seguras (YouTube, NordVPN, actualizaciones)."
            dev shell settings put global auto_time 1 > /dev/null 2>&1
            say "Le activé la fecha automática; si sigue mal, ponela a mano en Ajustes > Fecha y hora."
        else
            say "Fecha y hora del proyector: bien."
        fi
    fi
}

# -------------------------------------------------------------------- en orden

main() {
    if [ -n "$SERVER" ] && { [ -z "$ACCOUNT" ] || [ -z "$SECRET" ]; }; then
        say "Faltan datos. Va así: bash mac.sh SERVIDOR USUARIO CLAVE"
        return 2
    fi
    case "$NORD" in
        '') ;;
        nord | NORD | Nord) ;;
        *)
            say "Lo último tiene que ser «nord» (o nada)."
            return 2
            ;;
    esac

    RESULT=''
    if [ -n "$SERVER" ]; then
        check_provider
    fi
    if [ "$RESULT" != entra ] && desktop_account; then
        try_desktop
    fi
    if [ -n "$SERVER" ]; then
        if [ -n "$NORD" ] && [ "$RESULT" = entra ]; then
            say "  → Entra directo: no hace falta NordVPN (se lo saco al proyector)."
        elif [ -n "$NORD" ]; then
            nord_setup || return 1
        fi
    fi

    step "El proyector"
    if ! get_adb; then
        say "NO SEGUÍ: no pude bajar adb. Revisá internet en la Mac y pegá el comando otra vez."
        return 1
    fi
    adb_ start-server > /dev/null 2>&1
    if ! find_projector; then
        not_found
        return 1
    fi
    say "Proyector encontrado: $SERIAL"

    step "Las apps"
    update_apps

    if [ -n "$SERVER" ]; then
        step "La cuenta"
        if [ -n "$(installed "$TV" versionCode)" ]; then
            enter_account && snapshot
        else
            say "71460 TV no quedó instalada: no escribo la cuenta."
            FAILED=1
        fi
    fi

    report

    say ""
    if [ $FAILED -eq 0 ]; then
        say "LISTO. Mirá el proyector."
    else
        say "TERMINÓ CON ALGÚN PROBLEMA."
    fi
    return $FAILED
}

main 2>&1 | tee "$WORK/salida.txt"
STATUS=${PIPESTATUS[0]}
# Lo impreso no trae la cuenta ni los datos de Nord.
if command -v pbcopy > /dev/null 2>&1 && pbcopy < "$WORK/salida.txt"; then
    say ""
    say "YA ESTÁ COPIADO. Volvé al chat con Claude y pegá con  Cmd + V"
fi
exit "$STATUS"
