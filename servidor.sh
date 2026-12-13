#!/bin/bash
# Le pregunta al servidor de una cuenta (Xtream) desde esta red y cuenta qué
# contesta, para saber de dónde viene un error como el 512. No instala nada
# ni toca el proyector.
#
#   bash servidor.sh SERVIDOR USUARIO CLAVE
#
# El informe queda en el portapapeles y en el Escritorio (tiagotv-servidor.txt).
# El usuario y la clave no salen en el informe. Para saber con qué operadora
# sale esta red a internet, le pregunta el nombre a ipinfo.io.

SERVER="${1:-}"
ACCOUNT="${2:-}"
SECRET="${3:-}"
if [ -z "$SERVER" ] || [ -z "$ACCOUNT" ] || [ -z "$SECRET" ]; then
    echo "Va así: bash servidor.sh SERVIDOR USUARIO CLAVE"
    exit 2
fi

WORK=$(mktemp -d "${TMPDIR:-/tmp}/tiagotv.XXXXXX") || exit 1
trap 'rm -rf "$WORK"' EXIT
REPORT="$WORK/informe.txt"

case "$SERVER" in
    http://* | https://*) URL="${SERVER%/}" ;;
    *) URL="http://${SERVER%/}" ;;
esac
HOSTPORT="${URL#*://}"
HOSTPORT="${HOSTPORT%%/*}"
HOST="${HOSTPORT%%:*}"

out() { printf '%s\n' "$*" >> "$REPORT"; }

# Lo que pasa por acá sale sin el usuario ni la clave.
redact() {
    local line
    while IFS= read -r line || [ -n "$line" ]; do
        line=${line//"$ACCOUNT"/(usuario)}
        line=${line//"$SECRET"/(clave)}
        printf '%s\n' "$line"
    done | sed -e 's/\(username=\)[^& "<]*/\1(usuario)/g' -e 's/\(password=\)[^& "<]*/\1(clave)/g'
}

words() { tr -d '\r' | sed -e 's/<[^>]*>/ /g' | tr -s ' \t\n' ' ' | sed -e 's/^ //' -e 's/ $//' | cut -c1-300; }

# $1 = qué se pregunta, $2 = dirección, el resto = opciones de curl.
ask() {
    local title="$1" url="$2" meta code text
    shift 2
    : > "$WORK/h"
    : > "$WORK/b"
    meta=$(curl -sS -L --max-redirs 5 -m 15 --compressed -D "$WORK/h" -o "$WORK/b" \
        -w '%{http_code} · IP %{remote_ip} · %{time_total} s' "$@" "$url" 2> "$WORK/e")
    out ""
    out "-- $title"
    out "   código $meta"
    if [ -s "$WORK/e" ]; then
        out "   $(head -1 "$WORK/e" | redact)"
    fi
    grep -iE '^(HTTP/|server:|via:|content-type:|content-length:|location:|cf-ray:|cf-cache-status:|x-powered-by:|x-cache:|retry-after:|www-authenticate:)' "$WORK/h" 2> /dev/null \
        | tr -d '\r' | redact | sed -e 's/^/   /' >> "$REPORT"
    code="${meta%% *}"
    if grep -q '"user_info"' "$WORK/b" 2> /dev/null; then
        # La respuesta de una cuenta trae sus datos: solo si entró o no.
        if grep -Eq '"auth" *: *"?1' "$WORK/b"; then
            out "   RESULTADO: cuenta aceptada"
        else
            out "   RESULTADO: contesta, pero no acepta el usuario o la clave"
        fi
    else
        text=$(words < "$WORK/b" | redact)
        if [ -n "$text" ]; then
            out "   texto: «$text»"
        fi
        if [ "$code" != 200 ]; then
            out "   RESULTADO: no entra"
        fi
    fi
    rm -f "$WORK/h" "$WORK/b" "$WORK/e"
}

account() { ask "$1" "$2/player_api.php" -G --data-urlencode "username=$ACCOUNT" --data-urlencode "password=$SECRET" "${@:3}"; }

echo "Pregunto al servidor (medio minuto)..."

out "INFORME DEL SERVIDOR · $(date '+%Y-%m-%d %H:%M %Z')"
out "Servidor: $URL"
if command -v dig > /dev/null 2>&1; then
    out "Su dirección según esta red: $(dig +short +time=3 +tries=1 "$HOST" 2> /dev/null | tr '\n' ' ')"
    out "Su dirección según 1.1.1.1:  $(dig +short +time=3 +tries=1 "$HOST" @1.1.1.1 2> /dev/null | tr '\n' ' ')"
fi
who=$(curl -sS -m 8 https://ipinfo.io/json 2> /dev/null | tr -d '\r' | sed -n -e 's/.*"org": *"\([^"]*\)".*/\1/p' -e 's/.*"country": *"\([^"]*\)".*/\1/p' | tr '\n' ' ')
out "Esta red sale a internet por: ${who:-no se pudo saber}"

ask "La portada del servidor, sin cuenta" "$URL/"
ask "El servidor, sin cuenta" "$URL/player_api.php"
account "La cuenta, preguntando como la Mac" "$URL"
account "La cuenta, preguntando como TiagoTV en la Mac (VLC)" "$URL" -A "VLC/3.0.18 LibVLC/3.0.18"
account "La cuenta, preguntando como la app" "$URL" -A "Mozilla/5.0 (Linux; Android 6.0; M2e Build/MRA58K; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/48.0.2564.106 Safari/537.36 TiagoTV/0.1.4"
account "La cuenta, preguntando como el proyector" "$URL" -A "Dalvik/2.1.0 (Linux; U; Android 6.0; M2e Build/MRA58K)"
case "$URL" in
    http://*)
        if [ "$HOSTPORT" = "$HOST" ]; then
            account "La cuenta, por https" "https://$HOST"
        fi
        ;;
esac

echo ""
cat "$REPORT"
echo ""
echo "=================================================================="
if [ -d "$HOME/Desktop" ]; then
    cp "$REPORT" "$HOME/Desktop/tiagotv-servidor.txt"
fi
if command -v pbcopy > /dev/null 2>&1 && pbcopy < "$REPORT"; then
    echo "YA ESTÁ COPIADO. Volvé al chat con Claude y pegá con  Cmd + V"
else
    echo "Copiá el texto de arriba y pegáselo a Claude."
fi
if [ -d "$HOME/Desktop" ]; then
    echo "(También quedó en el Escritorio: tiagotv-servidor.txt)"
fi
