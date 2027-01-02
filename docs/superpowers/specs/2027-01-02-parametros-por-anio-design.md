# Parámetros por año — diseño (PAR)

**Aprobado por Benjamin el 2027-01-02** ("sí, adelante con todo, y hacemos una sola actualización").

## Por qué
Los valores legales cambian cada enero. Hoy unos se editan en pantallas
distintas, otros solo en la BD y otros están escritos en el código, así que
cada año hacía falta una versión nueva. Objetivo: clonar el año y corregir
cifras a mano, sin publicar nada.

## Qué se construye
1. **Una pantalla única**, "Parámetros por año": selector de año, botón "Clonar
   año completo" y una pestaña por bloque. Sustituye a las cinco anteriores.
2. **Clonar** crea solo los bloques que falten en el año destino; nunca pisa.
3. Bloques: cotización, bases por grupo, solidaridad, horas extra, alternancia,
   escala IRPF, mínimos y reducciones, mínimos exentos, indemnización, tramos
   RETA, modelo 130, Sociedades y otros límites.
4. **Cálculos**: reducción SMI del art. 85.3 RIRPF, cuota de solidaridad
   (art. 19 bis LGSS) en nómina, 130 por año y trimestre, Sociedades por tamaño,
   e IRPF sin modelo 145 con la escala vigente (en 2027 daba 0 %).

## Enfoques
- **Pantalla única guiada por un catálogo en el backend (elegido).** Un bloque
  nuevo = una entrada en el catálogo; la pantalla no cambia.
- Retocar cada pantalla: más rápido, pero los valores siguen repartidos.

## Reglas
- Lectura: fila del año o la del último año anterior. Nunca 0 en silencio.
- Un campo obligatorio vacío o no numérico se rechaza al guardar.
- Editar un año sin datos propios crea ese año; no toca el que se heredaba.
- Migración aditiva: lo ya editado por el usuario no se sobrescribe. El RETA
  2026 solo se corrige si sigue exactamente con los valores sembrados en V117.

## Modelo 130 (RDL 43/2026)
- 2026: 5 %/2.000 € en 1T-3T; 10 %/3.000 € en 4T. Tipo 20 %.
- 2027: 5 %/2.000 €; tipo 20 %, o 19 % si la cifra de negocios de estimación
  directa de **dos años antes** fue inferior a 250.000 € o no hubo actividad.
  El editor propone el tipo, dice por qué y deja cambiarlo.

## Se queda fijo
Tipos de IVA (ligados a las casillas del 303) y plazos de presentación.

## Fuera
IVA de declaración anual, 130 por cuota del último ejercicio, exención de 130
por debajo de 85.000 € y nuevos plazos de VeriFactu.
