#!/bin/bash
# TiagoTV desde una Mac, por Wi-Fi: instala o actualiza las apps del proyector
# y escribe la cuenta de 71460 TV, para no tipearla con el mando.
#
#   bash mac.sh                          instala o actualiza
#   bash mac.sh SERVIDOR USUARIO CLAVE   además borra lo guardado en 71460 TV
#                                        y escribe esa cuenta
#
# La cuenta solo se usa para probarla contra su servidor y para escribirla en
# el proyector: no se guarda en la Mac ni aparece en lo que imprime.
#
# PROYECTOR=192.168.1.50 bash mac.sh ...   va directo a esa dirección.

BASE="${TIAGOTV_BASE:-https://github.com/ultimatecook/tiagotv/raw/m2e}"
TV=com.tiagotv.androidtv
HOME_APP=com.tiago.proyector
MARKERS="$HOME_APP $TV com.lc.appstore"
SERVER="${1:-}"
ACCOUNT="${2:-}"
SECRET="${3:-}"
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
    curl -sS -L --max-redirs 5 -m 15 -o "$body" -w '%{http_code}' "$@" -G \
        --data-urlencode "username=$ACCOUNT" --data-urlencode "password=$SECRET" \
        "$(provider_url)/player_api.php" 2> /dev/null
}

# $1 = quién pregunta, $2 = su User-Agent (vacío: el de curl).
ask_provider() {
    local body="$WORK/respuesta" code text
    if [ -n "$2" ]; then
        code=$(fetch_account "$body" -A "$2")
    else
        code=$(fetch_account "$body")
    fi
    case "$code" in
        '' | 000) say "  $1: no contesta" ;;
        200)
            if grep -Eq '"auth" *: *"?1' "$body" 2> /dev/null; then
                say "  $1: entra, cuenta aceptada"
            elif grep -Eq '"auth" *: *"?0' "$body" 2> /dev/null; then
                say "  $1: contesta, pero no acepta el usuario o la clave"
            else
                say "  $1: contesta 200"
            fi
            ;;
        *)
            text=$(tr -d '\r' < "$body" 2> /dev/null | sed -e 's/<[^>]*>/ /g' | tr -s ' \t\n' ' ' | sed -e 's/^ //' -e 's/ $//' | cut -c1-100)
            if printf '%s' "$text" | grep -Fq -e "$ACCOUNT" -e "$SECRET" -e 'username=' -e 'password='; then
                text=''
            fi
            say "  $1: error $code${text:+ «$text»}"
            ;;
    esac
    # La respuesta buena trae la cuenta adentro: no se queda en el disco.
    rm -f "$body"
}

check_provider() {
    step "El servidor de la cuenta, probado desde esta red"
    ask_provider "como la Mac" ""
    ask_provider "como la app" "Mozilla/5.0 (Linux; Android 6.0; M2e Build/MRA58K; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/48.0.2564.106 Safari/537.36 TiagoTV/0.1.4"
    ask_provider "como el proyector" "Dalvik/2.1.0 (Linux; U; Android 6.0; M2e Build/MRA58K)"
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
            say "Con la fecha mal fallan las conexiones seguras (YouTube, actualizaciones)."
        else
            say "Fecha y hora del proyector: bien."
        fi
    fi
}

# -------------------------------------------------------------------- en orden

if [ -n "$SERVER" ] && { [ -z "$ACCOUNT" ] || [ -z "$SECRET" ]; }; then
    say "Faltan datos. Va así: bash mac.sh SERVIDOR USUARIO CLAVE"
    exit 2
fi

if [ -n "$SERVER" ]; then
    check_provider
fi

step "El proyector"
if ! get_adb; then
    say "NO SEGUÍ: no pude bajar adb. Revisá internet en la Mac y pegá el comando otra vez."
    exit 1
fi
adb_ start-server > /dev/null 2>&1
if ! find_projector; then
    not_found
    exit 1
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
    say "TERMINÓ CON ALGÚN PROBLEMA: copiá todo este texto y pasáselo a Claude."
fi
exit $FAILED
