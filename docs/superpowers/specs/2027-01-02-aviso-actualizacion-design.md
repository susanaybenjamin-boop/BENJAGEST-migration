# UPD-AVISO — Aviso en pantalla mientras BENJAGEST se actualiza

**Aprobado por Benjamin el 2027-01-02.**

## Por qué

Tras la descarga, la app se cierra y durante unos 30 s (más lo que tarde en
abrirse) no se ve nada: parece que ya está actualizada.

## Qué hace

- Aviso abajo a la derecha, en la pantalla donde estaba BENJAGEST, por encima de
  las demás ventanas y sin quitar el teclado. Sin botones, sin X y sin Alt+F4.
- Cuatro pasos reales: cerrando, deteniendo el servicio, instalando, abriendo.
  Sin porcentaje: `msiexec /qn` no lo da y no se inventa.
- Se cierra cuando la ventana de BENJAGEST ya se ve.
- Si falla, pide reiniciar o tarda demasiado, lo dice y se cierra al minuto.
- Textos en ES y EN, según el idioma de la app.

## Enfoques

1. **Proceso propio en la sesión del usuario (elegido).** Lo lanza la app antes
   de cerrarse y lee `logs/update.log` y `update-done.marker`.
2. Que lo muestre la propia app: descartado, viva bloquea sus jar (avería del
   15-jul-2026).
3. Un ejecutable aparte: descartado, otra pieza que instalar y mantener.

Es independiente del vigía que reabre la app: si el aviso falla, la
actualización y la reapertura siguen igual. El backend no cambia.

## Límite

El aviso lo lanza la versión que se cierra: se ve por primera vez en la
actualización **siguiente** a la que lo incluya.

## Piezas

- `ui/.../update/update-notice.ps1` — la ventana.
- `ui/.../service/UpdateNotice.java` — la lanza y espera a que se vea (máx. 6 s).
- `BenjagestUiApplication.downloadAndInstall` — la llama antes de cerrarse.
- Los pasos dependen de los textos que escribe
  `SystemUpdateService.buildHelperScript`: si cambian allí, cambiar el `.ps1`.
