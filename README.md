# TiagoTV Inicio para el ViewSonic M2e

Una pantalla de inicio ligera con la estética de TiagoTV para el proyector ViewSonic M2e (Android 6, sin Google
Play). Trae «Quitar apps», para desactivar lo que sobra, y «Herramientas», con los datos reales del proyector.

Esta rama solo guarda instalables para este proyector y no se actualiza sola. También trae `71460TV.apk`, la app
de TiagoTV para Android TV compilada para Android 6 (ver «71460 TV» abajo).

## 71460 TV

`71460TV.apk` es la app de `apps/androidtv` (versión 0.1.2) con la página para WebViews anteriores a Chrome 53:
el proyector trae Chromium 48 y no se puede actualizar. Está firmada con una clave de depuración: una versión
firmada con otra clave no se instala encima, hay que desinstalar antes (y volver a poner el usuario).

Desde el Mac, con la depuración por red del proyector activada:

```
curl -L -o ~/Downloads/71460TV.apk https://github.com/ultimatecook/tiagotv/raw/m2e/71460TV.apk
adb connect 192.168.1.151:5555
adb install -r ~/Downloads/71460TV.apk
```

Con pendrive: copia `71460TV.apk` al pendrive y ábrelo en **File Management**, como el Inicio.

SHA-256 de `71460TV.apk`:

`04b5ca3d43ab3aa8a6f4f346cda39143daac631577b9c568ce510bfdea4574e6`

## Instalar sin pendrive

1. En el proyector: Ajustes → Seguridad → activa «Orígenes desconocidos».
2. Abre **Aptoide** e instala **Downloader** (de AFTVnews). Comprueba que el autor sea AFTVnews.
3. En Downloader escribe esta dirección y acepta instalar:

   `github.com/ultimatecook/tiagotv/raw/m2e/TiagoTV-Inicio.apk`

4. Pulsa Inicio en el mando y elige **TiagoTV Inicio** («Solo una vez» para probar, «Siempre» cuando te guste).

## Instalar con pendrive

Copia `TiagoTV-Inicio.apk` a un pendrive en FAT32, conéctalo al proyector, ábrelo en **File Management** e
instálalo.

## Comprobar el archivo

SHA-256 de `TiagoTV-Inicio.apk`:

`8cdcc21aaa257195537ae061b10c4c4df9b23eaa20e610adfe6b4055ff570653`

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
