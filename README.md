# TiagoTV Inicio para el ViewSonic M2e

Una pantalla de inicio ligera con la estética de TiagoTV para el proyector ViewSonic M2e (Android 6, sin Google
Play). Trae «Quitar apps», para desactivar lo que sobra, y «Herramientas», con los datos reales del proyector.

Esta rama solo guarda el instalable y su código. No forma parte de TiagoTV ni de su app para Android TV, y no se
actualiza sola.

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

`2acb6ad6b30accd28eb4b0e46ee21673108c8659ccbd1b559da08197742aaf3b`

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
