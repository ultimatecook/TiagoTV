#!/bin/bash
# Mira la memoria del proyector mientras se usa 71460 TV y, si la app se
# cierra, guarda lo que anotó el proyector en ese momento. Al terminar, todo
# queda copiado para pegárselo a Claude.
#
#   bash memoria.sh                      proyector en 192.168.1.131
#   PROYECTOR=192.168.1.50 bash memoria.sh
#
# No imprime usuarios, contraseñas ni direcciones de los videos.

TV=com.tiagotv.androidtv
SERIAL="${PROYECTOR:-192.168.1.131}"
case "$SERIAL" in
    *:* | emulator-*) ;;
    *) SERIAL="$SERIAL:5555" ;;
esac
STEP="${PASO:-5}"
LIMIT="${MINUTOS:-12}"
OUT="$HOME/memoria.txt"
ADB="${ADB:-$(command -v adb 2> /dev/null)}"
if [ -z "$ADB" ] || [ ! -x "$ADB" ]; then
    ADB="$HOME/Downloads/platform-tools/adb"
fi
if [ ! -x "$ADB" ]; then
    echo "No encuentro adb en esta Mac. Corré primero el comando de mac.sh, que lo baja."
    exit 1
fi

WORK=$(mktemp -d "${TMPDIR:-/tmp}/memoria.XXXXXX") || exit 1
trap 'rm -rf "$WORK"' EXIT

# Un pedido al proyector, cortado a los 20 s: cuando Android se queda sin
# memoria, «dumpsys» puede no contestar nunca.
d() {
    local out="$WORK/out.$RANDOM" p n=0
    "$ADB" -s "$SERIAL" "$@" < /dev/null > "$out" 2> /dev/null &
    p=$!
    while kill -0 "$p" 2> /dev/null; do
        n=$((n + 1))
        if [ $n -gt 100 ]; then
            kill "$p" 2> /dev/null
            break
        fi
        sleep 0.2
    done
    wait "$p" 2> /dev/null
    tr -d '\r' < "$out"
    rm -f "$out"
}
say() { printf '%s\n' "$*" | tee -a "$OUT"; }

# Lo que pueda llevar la cuenta o la dirección de un video, tapado.
redact() {
    sed -E -e 's#(username|password)=[^& "]*#\1=X#g' \
        -e 's#/(live|movie|series|timeshift)/[^/ "]+/[^/ "]+/#/\1/X/X/#g' \
        -e 's#(https?://)[^ "]*#\1(dirección)#g'
}

app_pid() { d shell ps | awk -v app="$TV" '$NF == app {print $2; exit}'; }

# «Java 12 MB · nativo 30 MB · gráficos 5 MB · total 140 MB» de la app.
app_memory() {
    d shell dumpsys meminfo "$TV" | awk '
        /Java Heap:/ {j = $3}
        /Native Heap:/ {n = $3}
        /Graphics:/ {g = $2}
        /Private Other:/ {o = $3}
        /TOTAL:/ && !t {t = $2}
        END {
            if (t == "") { print "app: no está"; exit }
            printf "Java %d · nativo %d · gráficos %d · otro %d · total %d MB\n", j/1024, n/1024, g/1024, o/1024, t/1024
        }'
}

free_memory() {
    d shell cat /proc/meminfo | awk '
        /^MemFree:/ {f = $2}
        /^Cached:/ {c = $2}
        END {printf "libre %d MB (+%d en caché)", f/1024, c/1024}'
}

: > "$OUT"
"$ADB" start-server > /dev/null 2>&1
case "$SERIAL" in
    *:*) "$ADB" connect "$SERIAL" > /dev/null 2>&1 ;;
esac
if [ "$(d shell echo ok)" != ok ]; then
    echo "No llego al proyector en $SERIAL. Fijate que esté prendido y pegá el comando otra vez."
    exit 1
fi

say "== Proyector"
say "$(d shell getprop ro.product.model) · Android $(d shell getprop ro.build.version.release)"
say "71460 TV $(d shell dumpsys package $TV | awk -F= '/versionName/ {print $2; exit}')"
say "WebView $(d shell dumpsys package com.google.android.webview | awk -F= '/versionName/ {print $2; exit}')$(d shell dumpsys package com.android.webview | awk -F= '/versionName/ {print $2; exit}')"
say "Memoria: $(d shell cat /proc/meminfo | awk '/^MemTotal:/ {printf "%d MB", $2/1024}') · heap $(d shell getprop dalvik.vm.heapgrowthlimit) / $(d shell getprop dalvik.vm.heapsize)"
say ""

d logcat -c
pid=$(app_pid)
if [ -z "$pid" ]; then
    d shell am start -n "$TV/.MainActivity" > /dev/null
    sleep 5
    pid=$(app_pid)
fi
echo ""
echo ">>> Ahora, en el proyector, poné algo para ver (lo que se te cerraba)."
echo ">>> Esto mira la memoria cada $STEP segundos hasta que la app se cierre"
echo ">>> (como mucho $LIMIT minutos). No cierres esta ventana."
echo ""
say "== Memoria (cada $STEP s)"
start=$(date +%s)
died=''
while :; do
    now=$(( $(date +%s) - start ))
    if [ $now -gt $((LIMIT * 60)) ]; then
        break
    fi
    current=$(app_pid)
    if [ -z "$current" ]; then
        died="$now"
        say "$(printf '%4ds' "$now") la app se cerró · $(free_memory)"
        break
    fi
    if [ "$current" != "$pid" ]; then
        say "$(printf '%4ds' "$now") la app se volvió a abrir (otro proceso)"
        pid="$current"
    fi
    say "$(printf '%4ds' "$now") $(free_memory) · $(app_memory)"
    sleep "$STEP"
done

say ""
if [ -n "$died" ]; then
    say "== Lo que anotó el proyector al cerrarse"
else
    say "== No se cerró en $LIMIT minutos. Lo que anotó el proyector:"
fi
d logcat -d -v time -b main -b system -b crash \
    | grep -iE "$TV|ExoPlayer|MediaCodec|ACodec|OMX|lowmemory|Low Memory|Killing|has died|Fatal signal|DEBUG|AndroidRuntime|chromium|cr_|SurfaceFlinger.*(fail|error)" \
    | grep -vE "cr_Ime|InputMethodManager|D/AndroidRuntime|memtrack module" \
    | redact | cut -c1-200 | tail -70 | tee -a "$OUT"

say ""
say "== Lo último que pidió la app (71460 TV 0.1.10 o más nueva)"
d logcat -d -v time -b main \
    | grep -E "I/TiagoTV" \
    | redact | cut -c1-160 | tail -40 | tee -a "$OUT"

echo ""
if command -v pbcopy > /dev/null 2>&1 && pbcopy < "$OUT"; then
    echo "YA ESTÁ COPIADO. Volvé al chat con Claude y pegá con  Cmd + V"
else
    echo "Copiá lo de arriba y pegáselo a Claude (también quedó en $OUT)."
fi
