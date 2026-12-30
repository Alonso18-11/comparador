# Comparador de datos para QA

Compara archivos CSV, reportes de Excel y resultados de queries, e indica si **CUADRA** o **NO CUADRA**, con el detalle de las diferencias. Se usa desde una ventana de escritorio o por línea de comandos.

Automatiza una tarea común de QA: confirmar que un archivo nuevo coincide con el original, que un archivo no cambió después de un pase a producción, o que un reporte coincide con la base de datos.

> **Estado:** compara dos fuentes cualesquiera entre CSV, Excel `.xlsx` y query. Las queries se prueban con H2, una base de práctica en memoria.
> La ventana compara archivos; las queries se ejecutan por línea de comandos.
> El comportamiento detallado está en [docs/SPEC.md](docs/SPEC.md).

## Qué detecta

- Registros que están en un solo lado.
- Valores distintos, de texto, monto o fecha. Los montos usan una tolerancia configurable.
- Claves duplicadas o vacías, y montos o fechas inválidos.
- Diferencias en la cantidad de registros y en la suma de montos.

Los identificadores se comparan siempre como texto: `04172893` y `4172893` son distintos.

## Requisitos

- Java 17 o superior

No hace falta instalar Maven: el proyecto incluye Maven Wrapper, que descarga la versión correcta la primera vez.

## Compilar y probar

En Windows (PowerShell), desde la carpeta del proyecto:

```
.\mvnw.cmd test
.\mvnw.cmd package
```

`test` corre las pruebas. `package` también las corre y además genera dos programas:

- `target/comparador.jar`: línea de comandos.
- `target/comparador-ui.jar`: ventana de escritorio. Incluye las librerías del sistema operativo donde se compila, así que un `.jar` compilado en Windows solo se abre en Windows.

En CMD se puede escribir `mvnw.cmd test`; en Linux o macOS, `./mvnw test`.

## Ventana de escritorio

```
java -jar target/comparador-ui.jar
```

![Resultado de comparar los archivos de ejemplo](docs/ui/resultado.png)

Para probarla, elige `examples/collections-report.csv` a la izquierda y `examples/collections.csv` a la derecha.

1. **Elegir archivos.** Busca o arrastra los dos archivos, CSV o `.xlsx`. Si un Excel tiene varias hojas, elige cuáles usar.
2. **Revisar la propuesta.** Muestra la clave, las columnas y los tipos que detectó, y pregunta lo que no es seguro. Todo se puede corregir. Revisa sobre todo la clave.
3. **Resultado.** Filtra los problemas por tipo, busca por DNI o RUC y compara cada registro lado a lado.

- `Guardar Excel` guarda el resultado con **todos** los registros, también los que coinciden: revisa con quién lo compartes.
- `Guardar configuración` guarda un `.yml` que también sirve por línea de comandos. `Abrir configuración…` lo carga, y permite repetir la comparación con otros archivos.
- Nunca reemplaza un archivo existente, aunque Windows pregunte si quieres hacerlo.
- Los archivos no salen de la computadora y no se guarda historial.

Se puede usar solo con teclado: Tab para avanzar, flechas en las tablas, Enter para la acción principal, Esc para cancelar una comparación y Ctrl+Tab para cambiar de pestaña.

## Línea de comandos

```
java -jar target/comparador.jar mi-config.yml
```

Las rutas relativas parten de la carpeta donde se ejecuta el comando.

### Generar la configuración

No hace falta escribirla desde cero. `init` lee los dos archivos, CSV o `.xlsx`, y escribe un borrador:

```
java -jar target/comparador.jar init reporte.xlsx original.csv mi-config.yml
```

Detecta el formato de cada archivo, dónde empieza la tabla, los subtotales, la clave, las columnas que se corresponden y su tipo. Usa solo reglas y no envía nada fuera del equipo.

También resuelve casos frecuentes en reportes reales:

- Encuentra la clave aunque un lado haya perdido los ceros iniciales, y lo advierte.
- Si un cliente tiene varios pagos, propone cliente y fecha como clave.
- Si una columna de montos trae valores que no lo son, como `N/A`, indica en qué filas. Si son más del 5 %, la propone como texto y te avisa para que decidas.
- Si `03/05/2026` puede ser marzo o mayo, lo decide con las fechas del otro archivo. Si no puede, lo advierte.

**Revisa el borrador antes de comparar**, sobre todo la clave: los comentarios indican lo que no es seguro. Si un Excel tiene varias hojas, elige una con `reporte.xlsx#Hoja`. Nunca sobrescribe un archivo.

## Ejemplo: CSV contra CSV

La carpeta `examples/` trae dos archivos inventados. El derecho tiene a propósito un registro de menos, uno de más y un monto con dos dígitos invertidos:

```
java -jar target/comparador.jar examples/example.yml
```

```
Comparación: Nuevo contra original
Fecha:       28/12/2026 20:33:32
Izquierda:   examples\left.csv
Derecha:     examples\right.csv

                              Izquierda            Derecha
Registros                            15                 15
Suma de montos                 10653.64           10136.89
Solo en este lado                     1                  1
Claves duplicadas                     0                  0
Claves vacías                         0                  0
Montos inválidos                      0                  0

Claves comparadas                    14
Diferencias                           1

Resultado: NO CUADRA
```

El detalle guardado en `reports/`:

```
tipo,clave,fila,columna,valor_izquierdo,valor_derecho
Solo en izquierda,33218840,12,,,
Solo en derecha,02468135,16,,,
Diferencia,31860427,,MONTO,974.27,947.27
```

Los dos archivos tienen 15 registros: contar filas no habría bastado para encontrar el problema. En cambio, `736.2` contra `736.20` y los espacios sobrantes no se reportan, porque no son diferencias reales.

## Ejemplo: CSV contra query

Compara el mismo `left.csv` con el resultado de [cuotas.sql](examples/cuotas.sql). La base de práctica se crea en memoria al ejecutar, así que no hay que instalar nada:

```
java -jar target/comparador.jar examples/example-query.yml
```

```
Izquierda:   examples\left.csv
Derecha:     examples\cuotas.sql

                              Izquierda            Derecha
Registros                            15                 15
Suma de montos                 10653.64           10476.19
Solo en este lado                     1                  1
...
Diferencias                           1

Resultado: NO CUADRA
```

```
tipo,clave,fila,columna,valor_izquierdo,valor_derecho
Solo en izquierda,45900817,10,,,
Solo en derecha,06677889,6,,,
Diferencia,07773312,,MONTO / IMPORTE,1310.90,1301.90
```

En una query, `fila` es la posición en el resultado. Usa `ORDER BY` para que no cambie de una ejecución a otra.

## Ejemplo: Excel contra query

[report.xlsx](examples/report.xlsx) es un reporte inventado con lo que suele complicar una comparación: un título encima de la tabla, una fila de totales y algunos montos y fechas guardados como texto.

```
java -jar target/comparador.jar examples/example-excel.yml
```

```
Izquierda:   examples\report.xlsx
Derecha:     examples\cuotas-vencimiento.sql

                              Izquierda            Derecha
Registros                            15                 15
Suma de montos                  8768.49           10476.19
Solo en este lado                     1                  1
...
Diferencias                           2

Resultado: NO CUADRA
```

```
tipo,clave,fila,columna,valor_izquierdo,valor_derecho
Solo en izquierda,52011873,17,,,
Solo en derecha,48127706,13,,,
Diferencia,41936027,,MONTO / IMPORTE,763.2,736.20
Diferencia,09120045,,FECHA VENC. / VENCIMIENTO,2026-05-02,2026-02-05
```

En la última línea, el día y el mes están invertidos: el reporte dice 2 de mayo y la base, 5 de febrero.

## Ejemplo: reporte con subtotales y resultado en Excel

[report-agencies.xlsx](examples/report-agencies.xlsx) es un reporte inventado con el total arriba, subtotales por agencia, líneas en blanco y una nota al final. Se compara contra un CSV sin editarlo antes:

```
java -jar target/comparador.jar examples/example-agencies.yml
```

```
Izquierda:   examples\report-agencies.xlsx
Derecha:     examples\installments.csv

                              Izquierda            Derecha
Registros                            12                 12
Filas ignoradas                      12                  0
Suma de CAPITAL                 6830.07            6736.66
Suma de INTERES                  967.84             964.87
Suma de SEGURO                    68.25              68.25
Solo en este lado                     1                  1
...
Diferencias                           1

Resultado: NO CUADRA
```

Como un cliente tiene varias cuotas, la clave usa dos columnas: DNI y cuota.

Este ejemplo también genera un `.xlsx`. Su hoja "Registros" lista todos, con los problemas primero y las celdas distintas resaltadas. Estas son algunas de sus columnas:

| Estado | DNI / DOCUMENTO | CUOTA / NRO_CUOTA | INTERES (izquierda) | INTERES (derecha) |
|---|---|---|---|---|
| Diferencia | 70011223 | 9 | 41.73 | 47.13 |
| Solo en izquierda | 05544781 | 8 | 33.27 | |
| Solo en derecha | 02468135 | 1 | | 24.9 |
| Igual | 04172893 | 1 | 52.35 | 52.35 |

## Ejemplo: varias hojas contra un CSV irregular

[report-months.xlsx](examples/report-months.xlsx) es un reporte inventado con una hoja por mes. [payments.csv](examples/payments.csv) tiene título, subtotales y una nota final, y abrevia los estados: `PAG` en vez de `PAGADO`.

```
java -jar target/comparador.jar examples/example-months.yml
```

```
Izquierda:   examples\report-months.xlsx (hojas Enero, Febrero)
Derecha:     examples\payments.csv

                              Izquierda            Derecha
Registros                            10                 10
  Hoja Enero                          5
  Hoja Febrero                        5
Filas ignoradas                       0                  5
Suma de montos                  6024.84            6390.52
Solo en este lado                     1                  1
...
Valores equivalentes                  8
Diferencias                           2

Resultado: NO CUADRA
```

```
tipo,clave,fila,columna,valor_izquierdo,valor_derecho
Solo en izquierda,09120045 | 1,Febrero!6,,,
Solo en derecha,70011223 | 1,15,,,
Diferencia,07773312 | 1,,MONTO / IMPORTE,1301.9,1310.90
Diferencia,31860427 | 2,,ESTADO / EST,PENDIENTE,PAG
```

`PENDIENTE` contra `PAG` sí es una diferencia real: no están en el mismo grupo de valores equivalentes.

## Ejemplo: DNI sin ceros y varios pagos por cliente

[collections.csv](examples/collections.csv) perdió los ceros iniciales de los DNI y escribe las fechas como `2026 - 01 - 05`. Cada cliente tiene varios pagos, así que la clave es el cliente más la fecha:

```
java -jar target/comparador.jar examples/example-collections.yml
```

```
                                  Izquierda            Derecha
Registros                                 7                  7
Suma de montos                      4651.30            4291.30
Solo en este lado                         1                  1
...
Claves comparadas                         3
Ceros iniciales perdidos                  3
Diferencias                               1

Resultado: NO CUADRA
```

La diferencia está en un registro que además perdió el cero:

```
Cero inicial perdido,06051236 | 2026-02-05,,,06051236 | 2026-02-05,6051236 | 2026-02-05
Diferencia,06051236 | 2026-02-05,,MONTO / IMPORTE,150.00,105.00
```

`init` propone esta misma configuración a partir de los dos archivos.

## Configuración

```yaml
name: "Nuevo contra original"
left:
  path: "data/nuevo.csv"
  delimiter: ","          # opcional, por defecto coma
  encoding: "UTF-8"       # opcional, por defecto UTF-8
  header: true            # opcional; con false, las columnas se llaman "1", "2", "3"...
  thousandsSeparator: "," # opcional: acepta montos como 1,234.50 en este lado
  dateFormat: "dd/MM/yyyy" # opcional, por defecto dd/MM/yyyy
right:
  path: "data/original.csv"
key:                      # columnas que identifican el registro
  left: ["DNI"]
  right: ["DNI"]
compare:                  # opcional: columnas a comparar
  - left: "MONTO"
    right: "MONTO"
    type: amount          # amount | text | date
    tolerance: 0.01       # opcional, solo para amount
totals:                   # opcional: columna de monto que se suma en cada lado
  left: "MONTO"
  right: "MONTO"
report:
  path: "reports/"
  excel: true             # opcional, por defecto false: agrega el resultado en Excel
```

### Sumar varias columnas

`totals` también acepta una lista, de cualquier tamaño. Cada par se suma y se compara por separado:

```yaml
totals:
  - left: "CAPITAL"
    right: "CAPITAL"
  - left: "INTERES"
    right: "INTERES"
```

### CSV con títulos, subtotales o notas

```yaml
left:
  path: "data/reporte.csv"
  firstRow: 3            # opcional, por defecto 1: fila donde empieza la tabla
  totalLabel: "TOTAL"    # opcional: la última fila, que empieza con este texto, no se compara
  skipRows: ["SUBTOTAL", "Generado el"]   # opcional: otras filas que no son registros
```

Funcionan igual que en un Excel, como se explica abajo. Esas filas pueden tener cualquier cantidad de valores; los registros deben tener siempre la misma que la cabecera.

### Comparar un Excel

Cualquiera de los dos lados puede ser un `.xlsx`:

```yaml
left:
  type: excel            # csv | query | excel; por defecto csv
  path: "data/reporte.xlsx"
  sheet: "Cuotas"        # obligatorio solo si el archivo tiene varias hojas
  firstRow: 3            # opcional, por defecto 1: fila donde empieza la tabla
  header: true           # opcional; con false, las columnas se llaman "1" (A), "2" (B)...
  totalLabel: "TOTAL"    # opcional: la última fila, que empieza con este texto, no se compara
  skipRows: ["SUBTOTAL", "Generado el"]   # opcional: otras filas que no son registros
```

- Si el reporte tiene un título, indica en `firstRow` la fila de la cabecera, o la primera fila de datos si no hay cabecera.
- Se comparan los valores guardados, no los que se ven redondeados en pantalla.
- Las filas y columnas ocultas o filtradas también se comparan.
- `totalLabel` exige que la fila de totales sea la última: si hay datos después, la comparación se detiene con un error.
- `skipRows` ignora las filas que empiezan con alguno de esos textos, estén donde estén, junto con las filas vacías que tengan al lado. El resumen dice cuántas fueron. Una nota que no esté en la lista se trata como un registro, así que no se pierde sin que lo notes.
- No lee `.xls` ni archivos con contraseña. El archivo nunca se modifica.

`thousandsSeparator` y `dateFormat` también se pueden usar aquí y en una query.

### Varias hojas como una sola tabla

Si el reporte se reparte en hojas, por ejemplo una por mes, usa `sheets` en vez de `sheet`:

```yaml
left:
  type: excel
  path: "data/reporte.xlsx"
  sheets: ["Enero", "Febrero"]   # o "*" para todas, también las ocultas
```

Las demás opciones se aplican a cada hoja. Todas deben tener las mismas columnas, aunque estén en otro orden. Los reportes muestran la hoja y la fila, como `Enero!24`, y el resumen cuenta los registros de cada una.

### Valores equivalentes

Si cada lado escribe el mismo dato de otra forma, agrupa los valores que significan lo mismo:

```yaml
compare:
  - left: "ESTADO"
    right: "EST"
    type: text
    equivalents:         # solo para type: text
      - ["VIGENTE", "VIG"]
      - ["CANCELADO", "CAN", "C"]
```

El resumen cuenta cuántos se aceptaron así, en "Valores equivalentes". El texto debe ser exacto: `Vig` no es `VIG`.

### Fechas

Con `type: date`, `05/03/2026` y `2026-03-05` son iguales, y la hora se ignora. `dateFormat` indica cómo escribe las fechas cada lado:

- `dd/MM/yyyy` exige dos dígitos. Si el reporte trae `5/3/2026`, usa `d/M/yyyy`.
- El formato `2026-03-05` se acepta siempre.
- Una fecha que no existe, como `31/02/2026`, se reporta como "Fecha inválida".
- Los espacios alrededor de los separadores se ignoran: `2026 - 03 - 05` es `2026-03-05`.

Si un registro se identifica con una fecha, por ejemplo un cliente con varios pagos, indícalo con `types`. Sin él, toda la clave se compara como texto:

```yaml
key:
  left: ["DNI", "FECHA"]
  right: ["DOCUMENTO", "FEC_PAGO"]
  types: ["text", "date"]   # uno por columna
```

### Comparar contra una query

Cualquiera de los dos lados puede ser una query:

```yaml
right:
  type: query
  url: "jdbc:h2:mem:practica"
  user: "qa"                             # opcional
  passwordEnv: "COMPARADOR_DB_PASSWORD"  # opcional: nombre de la variable de entorno
  queryFile: "consultas/cuotas.sql"
```

La contraseña no se escribe en el archivo, sino en una variable de entorno. En PowerShell, para la ventana actual y sin que quede en el historial:

```powershell
$env:COMPARADOR_DB_PASSWORD = [Net.NetworkCredential]::new('', (Read-Host 'Contraseña' -AsSecureString)).Password
```

- El archivo SQL debe tener una sola sentencia, que empiece con `SELECT` o `WITH`. Las demás se rechazan sin ejecutarse.
- Los cambios nunca se confirman (`rollback`). Aun así, usa un usuario sin permisos de escritura.
- Los identificadores deben venir como texto. Si la base guarda el DNI como número, perdió los ceros iniciales y no cuadrará.
- `NULL` equivale a vacío.
- Los nombres de columna son los que devuelve la base, casi siempre en mayúsculas.

En las rutas de Windows usa `/` en vez de `\`.

También lee archivos exportados de un AS/400: con espacios de relleno, una coma final en la cabecera y la marca de fin de archivo `0x1A`.

## Resultado

La consola muestra un resumen sin identificadores. En la carpeta de reportes se guardan estos archivos:

- `<name>_<AAAAMMDD_HHMMSS>.txt`: el mismo resumen, para adjuntar como evidencia.
- `<name>_<AAAAMMDD_HHMMSS>.csv`: el detalle de cada problema. Incluye la clave del registro, así que trátalo con el mismo cuidado que los datos originales.
- `<name>_<AAAAMMDD_HHMMSS>.xlsx`, solo con `excel: true`: el resumen y **todos** los registros, también los que coinciden, con su estado y los valores de los dos lados. Solo incluye las columnas de `key` y `compare`. Tiene más datos que el `.csv`, así que revisa con quién lo compartes.

Nunca se sobrescribe un reporte anterior.

### Ceros iniciales perdidos

Un DNI `06051236` que pasó por Excel puede llegar como `6051236`. Siguen siendo distintos y el resultado es `NO CUADRA`, pero se reportan como un solo problema y sus demás columnas también se comparan:

```
Cero inicial perdido,06051236,,,06051236,6051236
Diferencia,06051236,,MONTO,10.00,19.00
```

Si hay más de un candidato, no se empareja ninguno y salen como "Solo en izquierda" y "Solo en derecha".

| Código de salida | Significado |
|---|---|
| `0` | CUADRA |
| `1` | NO CUADRA |
| `2` | Error: la comparación no se pudo completar, o ningún lado tiene registros |

## Datos

Todos los datos de ejemplo y de pruebas son inventados. Las carpetas `data/` y `reports/` y los archivos `*.local.yml` no se suben a Git.
