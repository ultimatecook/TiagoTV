# TiagoTV Inicio para el ViewSonic M2e

Una pantalla de inicio ligera con la estética de TiagoTV para el proyector ViewSonic M2e (Android 6, sin Google
Play). Trae «Quitar apps», para desactivar lo que sobra, y «Herramientas», con los datos reales del proyector.

Esta rama solo guarda instalables para este proyector. También trae `71460TV.apk`, la app de TiagoTV para
Android TV compilada para Android 6 (ver «71460 TV» abajo).

## Actualizar sin pendrive

Desde TiagoTV Inicio 1.3, con el proyector en el Wi-Fi:

1. TiagoTV Inicio → **Herramientas** → **Buscar actualizaciones**.
2. Si hay una versión nueva de 71460 TV o de TiagoTV Inicio, la baja y abre el instalador de Android: pulsa
   **Instalar**.
3. Repite hasta que diga «Todo al día».

Lee `versiones.txt` de esta rama (`paquete|versionCode|versión|archivo|sha256|nombre`) y solo instala un archivo
cuyo SHA-256 coincide. Si dice «la fecha del proyector está mal», pon la fecha y la hora en los ajustes.

## Desde una Mac, sin pendrive y sin escribir con el mando

Con la Mac y el proyector en el mismo Wi-Fi, en la Terminal:

```
curl -fsSL https://github.com/ultimatecook/tiagotv/raw/m2e/mac.sh -o /tmp/tiagotv.sh && bash /tmp/tiagotv.sh
```

`mac.sh` baja adb si la Mac no lo tiene, busca el proyector en la red, e instala o actualiza lo que diga
`versiones.txt` (comprobando el SHA-256). La primera vez el proyector pregunta si permite la depuración: marca
«Permitir siempre» y acepta con el mando.

Para que además escriba la cuenta de 71460 TV, añade al final el servidor, el usuario y la contraseña, separados
por espacios. Si el proveedor rechaza la red de casa (error 512), añade también `nord`: pide una vez el usuario y la
contraseña de servicio de NordVPN (Nord Account → NordVPN → Configurar NordVPN manualmente), prueba la cuenta por
NordVPN desde la Mac (España primero; si la rechaza, Portugal, Francia, Países Bajos y Alemania) y deja 71460 TV
saliendo por el primer servidor de Nord que la acepta (solo esa app). En ese caso borra lo guardado en 71460 TV, escribe la cuenta, prueba el servidor desde la Mac y deja
una captura de la pantalla del proyector en el Escritorio. La cuenta no se guarda en la Mac ni sale en lo que
imprime.

Si 71460 TV se cierra sola, `memoria.sh` mira la memoria del proyector cada 5 segundos mientras se usa la app y,
cuando se cierra, guarda lo que anotó el proyector (sin cuentas ni direcciones de videos) y lo deja copiado:

    curl -fsSL https://github.com/ultimatecook/tiagotv/raw/m2e/memoria.sh -o ~/memoria.sh && bash ~/memoria.sh

Si la cuenta no entra (por ejemplo, error 512), `servidor.sh` con los mismos tres datos le pregunta al servidor
desde la Mac y deja un informe, sin el usuario ni la contraseña, en el portapapeles y en el Escritorio: dice si el
rechazo viene del servidor, de la red o de la forma en que se presenta la app.

## Instalar con pendrive

Copia `TiagoTV-Inicio.apk` y `71460TV.apk` a un pendrive en FAT32, conéctalo al proyector, ábrelos en
**File Management** e instálalos. Se instalan encima de la versión anterior sin perder nada.

## 71460 TV

`71460TV.apk` es la app de `apps/androidtv` (versión 0.1.10) con la página para WebViews anteriores a Chrome 53:
el proyector trae Chromium 48 y no se puede actualizar. La 0.1.10 achica las imágenes del proveedor antes de mostrarlas
en aparatos con poca memoria: un fondo 4K ocupaba unos 30 MB y, cargando cuatro a la vez, el proyector cerraba la app
mientras se navegaba el menú. También anota en el registro del proyector el tamaño de lo que pide (sin direcciones ni
cuenta), para que `memoria.sh` muestre qué pasó si se vuelve a cerrar. La 0.1.9 guarda menos video por adelantado en aparatos con poca
memoria (unos 37 MB en el M2e en vez de 144): con el proveedor real, el proyector se quedaba sin memoria y cerraba la app. La 0.1.8 le pide la cuenta al servidor con el mismo nombre que
TiagoTV en la Mac (`VLC/3.0.18 LibVLC/3.0.18`): el panel del proyector daba 512 al navegador y a Android, y a
TiagoTV en la Mac lo dejaba entrar desde la misma red. `mac.sh` también pregunta así, y si la cuenta entra directo
no pone NordVPN aunque se le pida. Desde la 0.1.5 puede salir a internet por NordVPN (lo
activa `mac.sh … nord`); la 0.1.6 dice por qué no conecta, si no conecta; la 0.1.7 acepta
el certificado de Nord aunque traiga otro nombre de Nord. Desde la 0.1.4:

- Si el servidor del proveedor rechaza a la app (por ejemplo con un error 512), prueba otra vez con el nombre
  propio del equipo y se queda con el que el servidor acepta, también para reproducir.
- El mensaje de error muestra lo que contesta el servidor.
- Lo que escribiste en la cuenta se conserva aunque la prueba falle: al volver a abrir la app solo hay que pulsar
  «Probar y guardar».

Desde la 0.1.3:

- **Teclado propio.** El teclado del proyector se cerraba al abrirse. Ahora, en la pantalla de la cuenta, OK sobre
  un campo abre un teclado de la app: flechas y OK escriben, «Listo» pasa al campo siguiente, Atrás lo cierra.
- Las carátulas por HTTPS cargan en Android 6 (lleva los certificados raíz que le faltan).
- El reproductor guarda menos vídeo en memoria en equipos con poca RAM.
- Aparece también en listas de apps que no son de Android TV.
- El usuario y la contraseña ya no quedan en el registro del sistema.

Está firmada con una clave de depuración: una versión firmada con otra clave no se instala encima, hay que
desinstalar antes (y volver a poner el usuario).

## Comprobar los archivos

SHA-256 de `71460TV.apk` (0.1.7):

`dba4457ffaf305abfea0533bbd81a15cc630275680ce7eabbb72a1dc8d02fa95`

SHA-256 de `TiagoTV-Inicio.apk` (1.3):

`798b0a6c6aef202ca06198b533ecece843916df8cfed0c32c0e27615bb3192ef`

## Pantalla de inicio

ViewSonic quitó la pantalla de Android para elegir el inicio. En TiagoTV Inicio, Herramientas → «Elegir pantalla de
inicio» hace la misma pregunta de Android: elige **TiagoTV Inicio** y pulsa **Siempre**. Desde la versión 1.2, al
encender el proyector TiagoTV Inicio se abre solo encima del menú de ViewSonic, salvo que hayas elegido el de ViewSonic
con «Siempre».

## Volver atrás

- **Inicio de ViewSonic:** Herramientas → «Elegir pantalla de inicio», o el botón «Menú ViewSonic».
- **Recuperar una app desactivada:** «Quitar apps» → «Desactivadas» → elige la app → «Activar».
- **Quitar TiagoTV Inicio:** en el inicio de ViewSonic, Apps Center → mantén OK sobre TiagoTV Inicio → desinstalar.

## Código

`fuente/` se compila sin Gradle con `fuente/build.sh` (aapt2, javac contra Android 6, d8 y apksigner). Para que
una versión nueva se instale encima de la anterior, hay que firmarla con la misma clave (`inicio-lite.keystore`),
que no está en este repositorio. Sin ella, `build.sh` crea una nueva y habrá que desinstalar la app antes de
instalar la nueva versión.

Las fuentes DM Sans y Bebas Neue van con su licencia SIL Open Font License en `fuente/assets/fonts/`.
