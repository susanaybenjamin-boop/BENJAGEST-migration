# Rediseño de Trabajos (TRB-R)

Aprobado por Benjamin el 2027-01-02 ("Constrúyelo así").

**Por qué.** Con 105 trabajos de un cliente la pantalla era una sola fila o una
lista plana sin meses, con 12 botones iguales y sin decir en qué factura está
cada trabajo.

**Qué cambia**
- Una sola puerta para la empresa propia: el menú (Mi empresa). Se quita la
  pestaña repetida de Mi gestión; las fichas de clientes conservan la suya.
- Cifras arriba: por facturar (siempre de todos los años), mes en curso y año.
- Filtros en una línea (año, cliente, Todos / Por facturar / Facturados); fechas
  y estado exacto en "Más filtros".
- Árbol cliente > mes > trabajo con subtotales.
- Barra de la selección con su suma; solo enseña las acciones que proceden. Su
  hueco es fijo para que la tabla no salte al seleccionar.
- Factura de cada trabajo: borrador abre el editor, emitida abre el PDF.
- Alta: propone unidad, cantidad y precio del último trabajo del cliente, total
  en vivo y "Guardar y otro".

**Cambia decisiones anteriores (aceptado)**
- TRB-G5: abre en el año en curso, no con todas las fechas. Lo pendiente de
  otros periodos sigue viéndose, atenuado.
- TRB-G4: el cliente se abre mostrando sus meses; los meses salen plegados.

**No cambia**: facturar, aprobar, duplicar, repetir, tarifas, sin límite de
filas, lo atenuado no entra al facturar el cliente entero.

**Errores que se corrigen**: editar un parte borraba los minutos del empleado;
la lista no se refrescaba al borrar la factura borrador.

**Enfoques.** Elegido: pantalla propia (`WorkLogsScreen`) que carga todo y
filtra en memoria. Descartados: retocar el archivo principal (sigue creciendo) y
consultar al servidor por cada filtro (las cifras no cuadrarían con la lista).
