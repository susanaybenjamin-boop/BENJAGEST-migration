# Auditoría VERI*FACTU de BENJAGEST — horizonte octubre 2028

> **Fecha:** 2026-12-19. **Alcance:** solo lectura del código (rama `feat/Benjamin`,
> commit `deb287df`) contrastado con la norma y con la documentación oficial de
> la AEAT. **No se ha tocado** código, BD real (13307), backend 8080, tablas del
> SIF ni el certificado FNMT, y **no se ha enviado nada a la AEAT**.
>
> **Supuesto de partida:** BENJAGEST como programa **de uso propio** de Benjamin
> (autónomo). Benjamin es a la vez **productor** (firma la declaración
> responsable) y **usuario**. Decisión previa (2026-10-21): no terminar
> BENJAGEST y contratar un programa certificado; esta auditoría responde a la
> pregunta nueva (2026-12-19): *¿qué haría falta si me quedo con mi programa?*

---

## 0. Resumen para Benjamin (en llano)

1. **Plazo.** Según la AEAT (FAQ actualizada el 27-nov-2026), los programas de
   facturación tienen que estar adaptados **antes del 6 de octubre de 2028**.
   Hasta entonces es "periodo de pruebas". Base: RDL 43/2026 (pendiente de
   convalidación en el Congreso; si no se convalida, habría que revisar la fecha).
2. **No hay que pedir permiso ni registrar el programa.** La AEAT lo dice
   claro: no hay homologación ni registro previo. Lo que hay es una
   **declaración responsable** que firma el que hace el programa (tú), sin firma
   electrónica, y que tiene que verse **dentro del propio programa** en cada
   versión. BENJAGEST ya la tiene en Configuración → Acerca de, pero **hay que
   corregirla** (ver §4): ahora promete más de lo que el programa hace.
3. **Alta como fabricante de software / CNAE / IAE:** la AEAT no dice nada de
   eso en sus preguntas frecuentes. **Pregúntalo a tu asesoría** antes de
   decidir. Esta auditoría no lo puede confirmar.
4. **Lo que ya está bien:** la "huella" de cada factura (el código que encadena
   una factura con la anterior) se calcula **exactamente** como pide la AEAT
   (comprobado hoy con el ejemplo oficial: da el mismo resultado). Las facturas
   validadas no se pueden editar ni borrar desde la app; se corrigen con
   rectificativa. El programa avisa si alguien toca una factura por debajo.
5. **Lo que está mal o falta** (lo importante):
   - El **código QR** de la factura apunta a la **web de pruebas** de Hacienda y
     a la dirección que no toca, y sale **más pequeño** de lo que manda la
     norma (24,7 mm; el mínimo es 30 mm).
   - El **envío a Hacienda** (modo VERI*FACTU) **no está terminado ni probado**.
   - El **modo sin envío** (NO VERI*FACTU) exige firmar electrónicamente cada
     factura y cada evento con un formato concreto (XAdES) y llevar un registro
     de eventos con un formato oficial. BENJAGEST firma, pero **no con ese
     formato**, y los eventos **no siguen el formato oficial**.
6. **Recomendación:** si te quedas con BENJAGEST, **usa el modo VERI*FACTU**
   (enviar cada factura a Hacienda en el momento). Es **menos trabajo** y **menos
   riesgo**: Hacienda da por bueno el programa que envía, y **no hace falta** ni
   la firma XAdES de cada factura ni el registro de eventos. Lo confirma la
   propia AEAT (ver §3). Esfuerzo estimado: **2–4 semanas de trabajo** con
   Claude + pruebas en el portal de pruebas de la AEAT con tu certificado.
   La alternativa (programa certificado de pago) sigue siendo la más tranquila.

---

## 1. Fuentes consultadas (2026-12-19)

| Fuente | URL |
|---|---|
| FAQ AEAT (portada, plazo 6-oct-2028) | https://sede.agenciatributaria.gob.es/Sede/iva/sistemas-informaticos-facturacion-verifactu/preguntas-frecuentes.html |
| FAQ firma | …/preguntas-frecuentes/firma.html |
| FAQ huella | …/preguntas-frecuentes/huella-hash.html |
| FAQ registro de eventos | …/preguntas-frecuentes/caracteristicas-requisitos-sif-registro-eventos_.html |
| FAQ conservación/accesibilidad/legibilidad | …/preguntas-frecuentes/caracteristicas-requisitos-sif-conservacion-accesibilidad-legibilidad.html |
| FAQ QR y leyenda | …/preguntas-frecuentes/posibilidad-remision-informacion-factura-parte-receptor.html |
| FAQ sistemas VERI*FACTU | …/preguntas-frecuentes/sistemas-verifactu.html |
| FAQ registros de alta | …/preguntas-frecuentes/registros-facturacion-alta.html |
| FAQ declaración responsable | …/preguntas-frecuentes/certificacion-sistemas-informaticos-declaracion-responsable.html |
| Especificación huella (v0.1.2) | https://www.agenciatributaria.es/static_files/AEAT_Desarrolladores/EEDD/IVA/VERI-FACTU/Veri-Factu_especificaciones_huella_hash_registros.pdf |
| Especificación QR (v0.5.0) | https://www.agenciatributaria.es/static_files/AEAT_Desarrolladores/EEDD/IVA/VERI-FACTU/DetalleEspecificacTecnCodigoQRfactura.pdf |
| FAQ desarrolladores (v1.4) | https://sede.agenciatributaria.gob.es/static_files/AEAT_Desarrolladores/EEDD/IVA/VERI-FACTU/FAQs-Desarrolladores.pdf |
| Ejemplos de declaración responsable | https://sede.agenciatributaria.gob.es/static_files/Sede/Tema/IVA/Verifactu/EjemplosDeclaracionResponsable(V0.5.1).pdf |
| Orden HAC/1177/2024 (consolidada) | https://www.boe.es/buscar/act.php?id=BOE-A-2024-22138 |
| RD 1007/2023 (RRSIF, consolidado a 25-nov-2026) | https://www.boe.es/buscar/act.php?id=BOE-A-2023-24840 |

**Qué se verificó de primera mano:** el texto de las FAQ citadas; el PDF de la
huella y el del QR (descargados y convertidos a texto; ejemplo oficial de huella
recalculado); los arts. 3, 6, 7 y 8 de la Orden y 8, 13, 16 del RRSIF en la
parte legible del BOE. **Solo por resumen (no literal):** arts. 9, 14, 15, 16,
20 y 21 de la Orden. **No verificado:** las tablas de campos del anexo de la
Orden (son imágenes), las URL exactas de los XSD/WSDL, y el texto de la DF 4ª
del RRSIF tras el RDL 43/2026 (la fecha 6-oct-2028 sale de la FAQ, no del BOE).

---

## 2. Tabla de requisitos

Leyenda de estado: **hecho** · **a medias** · **falta** · **n/a** (no aplica en
ese modo). Columna "Modo": **ambos**, **NVF** (solo NO VERI*FACTU), **VF** (solo
VERI*FACTU). El art. 3 de la Orden exime a los sistemas VERI*FACTU de los arts.
6.b–6.f, 7.f, 7.h–7.j, 8 y 9 mientras actúen como tales.

Esfuerzo: **S** ≤ 1 día · **M** 2–4 días · **L** 1–2 semanas (de trabajo con
Claude, incluida la verificación en ejecución que exige CLAUDE.md §10.ter).

### 2.1 Registro de facturación (integridad, huella, encadenamiento)

| # | Requisito | Norma / fuente | Modo | Estado en BENJAGEST | Esfuerzo |
|---|---|---|---|---|---|
| 1 | Generar un registro de alta por cada factura, simultáneamente a su expedición | RRSIF art. 8-9; Orden art. 10 | ambos | **a medias** — al validar se inserta `verifactu_registry` (`VerifactuRegistryService.registerIfActive`, `billing/verifactu/VerifactuRegistryService.java:90`), pero el registro **solo guarda huella, huella anterior, hora y tipo**; el resto del contenido se reconstruye de `sales_invoices`. La Orden pide un registro en XML con su contenido completo (anexo). El XML oficial existe (`AeatRegistroAltaXmlBuilder`) pero **no se usa** (solo lo llaman los tests). | M |
| 2 | Huella SHA-256 del alta con 8 campos en orden: IDEmisorFactura, NumSerieFactura, FechaExpedicionFactura, TipoFactura, CuotaTotal, ImporteTotal, Huella, FechaHoraHusoGenRegistro | Espec. huella v0.1.2 §3; Orden art. 13 | ambos | **hecho** — `VerifactuHashService.computeHash`. **Comprobado hoy:** la cadena del ejemplo oficial da `3C464DAF…8F12F60`, igual que el PDF de la AEAT. **Ojo:** no hay test en el repo con este vector oficial (grep de `89890001K` en `src/test`: 0 resultados). | S (añadir test) |
| 3 | La huella NO puede llevar campos extra | Espec. huella §3 | ambos | **a medias** — si la serie tiene `expedited_by_company_id` (factura expedida por la asesoría, TPB-4), el código **añade** `&EmitidaPorTercero=T&TerceroNif=…&TerceroNombre=…` a la cadena (`VerifactuHashService.java:148`). Eso **no está en la especificación**: la AEAT calcularía otra huella. Para las facturas propias de Benjamin no debería aplicar; **comprobar** que su serie no tiene tercero. | S |
| 4 | Encadenamiento: cada registro lleva NIF, número, fecha y huella del anterior | Orden art. 7.a | ambos | **a medias** — solo se guarda la huella anterior (`hash_previous`); faltan número y fecha del anterior (slice VF3-CHAIN pendiente en `plan-legal-2035.md`). Se pueden sacar por JOIN, pero el registro no los contiene. | S |
| 5 | Orden estable de la cadena | Orden art. 7 | ambos | **a medias** — `verifactu_registry.generated_at` es `TIMESTAMP` a segundos y `findLastHash` ordena solo por `generated_at DESC` (`VerifactuRegistryRepository.java:37`). Dos facturas validadas en el mismo segundo darían una cadena ambigua. Es el mismo fallo que V93 arregló para eventos, sin arreglar aquí. Riesgo bajo para un autónomo que valida a mano. | S |
| 6 | Antes de generar, comprobar que el último registro está bien encadenado y que su hora no va >1 min por delante | Orden art. 7.i | NVF | **falta** (exento en VF) | S |
| 7 | Inalterabilidad: no se puede modificar un registro; las correcciones van con registro nuevo | RRSIF art. 8.2.a; Orden art. 6 | ambos | **hecho** (con matiz) — solo se editan/borran borradores y proformas (`SalesInvoiceService.updateDraft:214`, `deleteDraft:946`); la validada se anula con rectificativa. No hay ningún `DELETE` sobre `verifactu_registry`/`sif_event_registry`/`audit_events`. Los únicos `UPDATE` cambian estado/firma, no la huella. **Matiz:** protección por **detección** (verificación de la cadena), no por bloqueo en BD (sin triggers). | — |
| 8 | Detección de anomalías + registro del evento | Orden art. 6, 9 | NVF | **hecho** — `AnomalyDetectionScheduler` al arrancar + verificación bajo demanda (`/api/billing/verifactu-registry/verify`, `/api/billing/sif-events/verify-now`). | — |
| 9 | Registro de **anulación** (factura emitida por error) con su huella de 5 campos | RRSIF art. 10; Orden art. 11; espec. huella §3.b | ambos | **falta** — no existe RegistroAnulacion; solo rectificativas. En la práctica Benjamin casi nunca lo necesitará, pero el sistema debe poder generarlo. | M |
| 10 | TipoFactura F1/F2/R1-R5 | Orden anexo | ambos | **hecho** — `deriveInvoiceTypeCode` + `invoice_type_code` guardado (V168). Falta el bloque de rectificativa en el XML (TipoRectificativa, FacturasRectificadas) — ver #14. | (en #14) |

### 2.2 Firma, eventos y conservación (lo que solo exige el modo NO VERI*FACTU)

| # | Requisito | Norma / fuente | Modo | Estado | Esfuerzo |
|---|---|---|---|---|---|
| 11 | Firma electrónica de **cada** registro de facturación y de evento, formato **XAdES Enveloped** (ETSI EN 319 132) con certificado cualificado | Orden art. 6.c, 14; FAQ firma | NVF | **a medias** — `XmlSignerService` firma con **XML-DSig simple**, no XAdES (lo dice su propia cabecera), y sobre un XML **inventado** (`urn:benjagest:verifactu-registry`), no el XML oficial. En VF **no hace falta**: *"Los SIF VERI\*FACTU no están obligados a firmar electrónicamente los registros"* (FAQ firma; RRSIF art. 16.3). | L |
| 12 | Registro de eventos: 9 tipos + resumen cada 6 h y al apagar, encadenado y firmado, en XML oficial | RRSIF art. 8.3; Orden art. 9; FAQ eventos | NVF | **a medias** — existe (`sif_event_registry`, V18; `SifEventLifecycle`, `SifEventScheduler` cada 6 h; `SUMMARY_SHUTDOWN`). **Pero:** (a) la huella del evento **no sigue la especificación**: usa `IDEmisor&TipoEvento&Payload&Huella&Fecha…` (`SifEventHashService.java`) en vez de los 9 campos oficiales `NIF&ID&IdSistemaInformatico&Version&NumeroInstalacion&NIF&TipoEvento&HuellaEvento&FechaHoraHusoGenEvento` (espec. huella §3.c); (b) tipos de evento como texto, no los códigos oficiales; (c) no se genera el XML oficial; (d) firma XML-DSig, no XAdES. En VF **no hace falta** (FAQ eventos). | L |
| 13 | Conservación y exportación de **todos** los registros de un periodo en formato legible | Orden art. 8 | NVF (art. 3) | **a medias** — se exportan los **eventos** (`/api/billing/sif-events/export.pdf|.csv`); **no hay exportación de los registros de facturación**. Conservación: sin purga automática (correcto). La obligación del usuario de guardar copia (plazo de las facturas, art. 19.1 RD 1619/2012) sigue vigente en ambos modos. | M |

### 2.3 Remisión a la AEAT (lo que exige el modo VERI*FACTU)

| # | Requisito | Norma / fuente | Modo | Estado | Esfuerzo |
|---|---|---|---|---|---|
| 14 | XML `RegistroAlta` conforme al XSD oficial | Orden art. 10 + anexo; XSD `SuministroInformacion.xsd` | VF | **a medias** — `AeatRegistroAltaXmlBuilder` + 4 tests golden. **Huérfano** (no cableado al envío). Faltan: bloque de rectificativa, exenciones (E1-E6/N1-N2), `RegistroAnterior` con número/fecha (#4), identidad real del SIF (#16). | M |
| 15 | Envío SOAP con certificado, procesar respuesta (Aceptado / AceptadoConErrores / Rechazado), control de flujo (espera inicial 60 s que la AEAT puede cambiar; hasta 1.000 registros por envío), reintento al menos cada hora, avisar al usuario de lo pendiente, marca de incidencia | Orden arts. 4, 5, 16; FAQ sistemas VERI*FACTU | VF | **a medias** — `AeatVerifactuClient`: TLS ya correcto (TLS-AEAT, 2026-11-21) y con certificado de cliente. **Pero** el sobre SOAP mete el XML **interno**, no el `RegistroAlta` oficial (TODO en `AeatVerifactuClient.java:216`); la respuesta se interpreta con `contains("Aceptado")`; no hay control de flujo ni aviso de pendientes. **Nunca probado contra la AEAT.** | L |
| 16 | Identidad del SIF en cada registro: NombreSistemaInformatico, IdSistemaInformatico (2 caracteres), Version, NumeroInstalacion, NIF del productor, TipoUsoPosibleSoloVerifactu, multi-OT | Orden anexo; art. 15 | ambos | **falta** — slice VF3-SIF pendiente. `SifEventLifecycle` usa una versión fija `"BENJAGEST-0.x"`. Decisión de Benjamin (valores) + S de código. | S |
| 17 | Subsanación y anulación remitidas | FAQ registros de alta | VF | **falta** | M |
| 18 | Pruebas en el portal de pruebas externas de la AEAT (`prewww1.aeat.es`) con el certificado FNMT | — (práctica obligada antes de producción) | VF | **falta** — requiere a Benjamin presente con su certificado. | M |
| 19 | Si se pasa a VF a mitad de año, quedarse en VF hasta el 31-dic | FAQ sistemas VERI*FACTU | VF | n/a hoy — tenerlo en cuenta al elegir fecha (mejor un 1 de enero). **Sin confirmar:** si el cambio NO VF → VF debe continuar la cadena o empezar una nueva (hoy NVF usa `mode=TEST` y VF usaría `PROD`: cadena nueva). Preguntarlo en el portal de pruebas / FAQ desarrolladores. | — |

### 2.4 Factura en papel/PDF: QR y leyenda

| # | Requisito | Norma / fuente | Modo | Estado | Esfuerzo |
|---|---|---|---|---|---|
| 20 | QR en **todas** las facturas, cualquier modalidad | Orden art. 20-21; FAQ QR | ambos | **hecho** (con interruptor `verifactu_print_qr`, V179; sin fecha de caducidad desde v0.1.69). Encenderlo antes del 6-oct-2028. | — |
| 21 | URL del QR según modo y entorno: VF → `https://www2.agenciatributaria.gob.es/wlpl/TIKE-CONT/ValidarQR`; NO VF → `https://www2.agenciatributaria.gob.es/wlpl/TIKE-CONT/ValidarQRNoVerifactu` (pruebas: `prewww2.aeat.es`) | Espec. QR v0.5.0 §5 | ambos | **mal** — `InvoiceQrService` (líneas de `ENDPOINT_TEST/PROD`): (a) **no existe** la variante `ValidarQRNoVerifactu`; (b) en NO VF usa el entorno de **pruebas** (`prewww2.aeat.es`) porque `mode=TEST`; (c) el de producción apunta a `www2.agenciatributaria.es`, no a `…agenciatributaria.gob.es`. | S |
| 22 | Tamaño 30×30 a 40×40 mm, corrección de errores nivel M | Orden art. 21; espec. QR | ambos | **mal** — nivel M correcto, pero el PDF lo pinta a **70×70 pt = 24,7 mm** (`InvoicePdfGenerator.java:361`), **por debajo del mínimo**. El comentario del código dice lo contrario: está equivocado. Debe ser ≥ 85 pt (30 mm); recomendable ~100 pt (35 mm). | S |
| 23 | Posición: primer elemento de la factura, arriba (centrado o a la izquierda), solo en la primera página | FAQ QR; espec. QR | ambos | **a medias** — el QR va en la fila 2 del bloque superior, en el centro. Revisar contra los ejemplos de la espec. QR (A4 vertical). | S |
| 24 | Leyenda «VERI\*FACTU» o «Factura verificable en la sede electrónica de la AEAT» **solo** en modo VF, legible (letra ≥ resto de datos) | RD 1619/2012 art. 6.5; Orden art. 20.1.b; espec. QR | VF | **a medias** — se pinta solo en VF (correcto, `complianceLabel`), pero a **6 pt**; la espec. pide tamaño igual o superior al resto de datos. | S |

### 2.5 Declaración responsable

| # | Requisito | Norma / fuente | Modo | Estado | Esfuerzo |
|---|---|---|---|---|---|
| 25 | Declaración del productor, por escrito, visible en el programa en cada versión; sin firma electrónica; sin registro previo | RRSIF art. 13; Orden art. 15.3; FAQ declaración | ambos | **hecho** en la forma — Configuración → Acerca de + PDF (`ManufacturerDeclaration`, `docs/declaracion-responsable.md`). | — |
| 26 | Contenido mínimo (Orden art. 15.1): nombre del sistema, **código único** (IdSistemaInformatico), versión completa, **componentes hardware/software**, **¿solo VERI\*FACTU? S/N**, **¿varios obligados? S/N**, **tipos de firma** (si NVF), productor (nombre, NIF), **dirección postal completa**, declaración de cumplimiento, **fecha y lugar (localidad y país)**; encabezado «DECLARACIÓN RESPONSABLE DEL SISTEMA INFORMÁTICO DE FACTURACIÓN» | Orden art. 15 (por resumen) | ambos | **a medias** — faltan el código del sistema, los componentes, las dos casillas S/N, la dirección postal completa (pone solo "España") y la localidad. | S |
| 27 | Que lo declarado sea **verdad** | RRSIF art. 13; LGT art. 201 bis | ambos | **mal** — la declaración actual afirma que se cumple **hoy** la modalidad NO VERI\*FACTU "con firma electrónica… integridad… inalterabilidad". Según esta auditoría **no es cierto todavía** (#11, #12, #13, #21, #22). Estamos en periodo de pruebas, pero conviene **rebajar el texto** cuanto antes. | S |

---

## 3. Recomendación: modo VERI*FACTU (confirmado)

**La hipótesis previa se confirma**: en modo VERI*FACTU **no hacen falta ni la
firma de cada registro ni el registro de eventos**.

- FAQ firma: *"Los SIF VERI\*FACTU no están obligados a firmar electrónicamente los registros generados."*
- FAQ eventos: el registro de eventos *"solo es obligatorio en el caso de los sistemas de emisión de facturas no verificables"*.
- RRSIF art. 16.3: no tienen *"la obligación de realizar la firma electrónica de los registros de facturación"*.
- Orden art. 3: a los sistemas VERI*FACTU *"no les serán de aplicación los artículos 6.b), 6.c), 6.d), 6.e), 6.f), 7.f), 7.h), 7.i), 7.j), 8 y 9"* (firma, controles de anomalías, conservación/exportación por el sistema y eventos).
- RRSIF art. 16.2: el sistema que remite se **presume** conforme con los requisitos de integridad del art. 8. Es el modo con **menos riesgo legal** para un productor que es también el único usuario.

**Comparación del trabajo pendiente (filas de la tabla):**

| | Modo VERI*FACTU | Modo NO VERI*FACTU |
|---|---|---|
| Común (#1-#5, #16, #20-#27) | sí | sí |
| Firma XAdES de cada registro y evento (#11) | **no** | L |
| Eventos en formato oficial (#12) | **no** | L |
| Exportación de registros (#13), control 1 min (#6) | **no** | M + S |
| XML oficial + envío + respuestas + flujo (#14, #15, #17) | L + M | no (pero el XML del registro sí, #1) |
| Pruebas con la AEAT (#18) | sí (portal de pruebas) | no (nadie valida: el riesgo se descubre en una inspección) |
| **Total aproximado** | **2–4 semanas** | **3–5 semanas**, y sin validación externa |

**Coste de VERI*FACTU que hay que aceptar:** cada factura sale hacia Hacienda
en el momento; hace falta internet y el certificado FNMT cargado en el
programa; hay que revisar de vez en cuando los rechazos. Si no hay conexión se
sigue facturando y se envía después con la marca de incidencia.

**Otras dos salidas**, para que la decisión sea completa:
1. **Programa certificado** (decisión del 2026-10-21): cero desarrollo y cero
   responsabilidad como productor. Sigue siendo lo más tranquilo.
2. **Aplicación gratuita de la AEAT** (Orden art. 19): para pocas facturas al
   mes puede bastar; BENJAGEST seguiría para la contabilidad importando las
   facturas emitidas.

---

## 4. Borrador de la declaración responsable

> Para cuando el modo VERI*FACTU esté terminado y probado. **No publicar este
> texto antes**: hasta entonces la declaración del programa debe decir con
> honestidad lo que hace (ver #27). Lo que va entre `[corchetes]` lo decide o
> lo rellena Benjamin. Estructura según Orden art. 15.1 y los ejemplos de la
> AEAT (EjemplosDeclaracionResponsable V0.5.1).

```
DECLARACIÓN RESPONSABLE DEL SISTEMA INFORMÁTICO DE FACTURACIÓN

a) Nombre del sistema informático: BENJAGEST
b) Código identificador del sistema: [BJ]  (2 caracteres; único entre los
   sistemas de este productor)
c) Identificador completo de la versión: [0.2.0]  (se rellena solo con la
   versión instalada)
d) Componentes hardware y software y breve descripción:
   Programa de escritorio para Windows 10/11 de 64 bits, instalado en el
   equipo del usuario. Se compone de: una interfaz gráfica (Java 21 /
   JavaFX), un servicio local (Java 21 / Spring Boot) y una base de datos
   MariaDB local. Funcionalidades de facturación: emisión de facturas
   completas, simplificadas y rectificativas (R1 a R5) con series de
   numeración; generación de registros de facturación de alta y de
   anulación con huella SHA-256 encadenada; remisión automática de los
   registros a la AEAT («VERI*FACTU»); código QR y leyenda «VERI*FACTU» en
   la factura; generación de la factura en PDF. El sistema incluye además
   módulos de contabilidad y gestión que no intervienen en la emisión de
   facturas.
e) ¿Se puede usar solo como «VERI*FACTU»?: [S]
f) ¿Permite su uso por varios obligados tributarios?: [N]  (si Benjamin
   factura también para clientes desde la asesoría, poner S)
g) Tipos de firma empleados (si no se usa como «VERI*FACTU»): no aplica.
h) Productor: Benjamín Recio López
i) NIF del productor: 74668351R
j) Dirección postal completa: [calle, número, código postal, localidad,
   provincia, España]

k) El productor arriba identificado declara bajo su responsabilidad que este
   sistema informático de facturación, en la versión indicada, cumple lo
   dispuesto en el artículo 29.2.j) de la Ley 58/2003, de 17 de diciembre,
   General Tributaria, en el Reglamento aprobado por el Real Decreto
   1007/2023, de 5 de diciembre, y en la Orden HAC/1177/2024, de 17 de
   octubre, y en las normas que los desarrollen.

l) En [localidad], España, a [día] de [mes] de [año].

Contacto: susanaybenjamin@gmail.com
```

**Notas al borrador:**
- Si se elige "solo VERI*FACTU = S", el programa **no debe poder** funcionar en
  NO VERI*FACTU: habría que quitar esa opción del selector (o declarar N y
  cumplir también todo el bloque 2.2).
- La casilla f) depende de cómo use Benjamin BENJAGEST: hoy el programa es
  multiempresa (asesoría). Si solo emite **sus** facturas, se puede declarar N;
  si emite facturas de clientes, S.
- Cada versión nueva es "un producto distinto" (FAQ declaración): la versión ya
  se rellena sola; la **fecha** habría que actualizarla si cambian las
  funciones de facturación.

---

## 5. Lo que añadirá la factura electrónica B2B (Ley Crea y Crece, RD 238/2026)

Separado de VERI*FACTU: VERI*FACTU trata de la **integridad del registro**; la
factura electrónica B2B trata del **formato y el intercambio** de la factura
entre empresas. Datos tomados de `docs/plan-legal-2035.md` (verificados contra
el BOE el 2026-07-10) y de la FAQ de la AEAT; **no reverificados hoy**:

- Solo afecta a las facturas a **empresas y autónomos**, no a particulares.
- La factura tendrá que emitirse en un **formato estructurado** (Facturae,
  UBL o compatibles con la norma europea EN 16931) y enviarse por la
  **solución pública de la AEAT** o por plataformas privadas interoperables.
- Habrá que comunicar **estados**: aceptación/rechazo y, sobre todo, la
  **fecha de pago efectivo** (el plan-legal la cifra en ≤ 4 días naturales).
- Plazo: depende de la **orden ministerial** de la solución pública, aún sin
  publicar; el plan-legal estima +24 meses desde ella para autónomos. El RDL
  43/2026 ha alineado el plazo de VERI*FACTU con este calendario.
- En BENJAGEST **no hay nada hecho** (ni Facturae ni UBL). Esfuerzo: **L o
  más** (generar y leer los formatos, conectarse a la solución pública,
  buzón de recepción, estados). Un PDF con QR **no** será suficiente para
  facturar a empresas cuando llegue.

---

## 6. Pasos siguientes propuestos (para decidir Benjamin)

1. **Preguntar a la asesoría**: ¿hacerte tu propio programa te obliga a
   darte de alta en algún epígrafe/CNAE? (la AEAT no lo dice).
2. **Elegir camino**: (A) programa certificado — sin cambios; (B) BENJAGEST en
   modo VERI*FACTU — bloque de trabajo de 2–4 semanas en 2027-2028.
3. **Arreglos pequeños que valen en cualquier caso** (si se sigue usando
   BENJAGEST con el QR encendido): tamaño del QR (#22), URL del QR (#21) y
   rebajar el texto de la declaración actual a lo que el programa hace de
   verdad (#27). Unas horas.
4. **Vigilar** la convalidación del RDL 43/2026 en el Congreso: si cae, vuelve
   el calendario anterior (1-jul-2027 para autónomos).
