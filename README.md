# Comparador de datos para QA

Herramienta de línea de comandos que compara archivos CSV, reportes de Excel y resultados de queries, e indica si **CUADRA** o **NO CUADRA**, con el detalle de las diferencias.

Automatiza una tarea común de QA: confirmar que un archivo nuevo coincide con el original, que un archivo no cambió después de un pase a producción, o que un reporte coincide con la base de datos.

> **Estado:** compara dos fuentes cualesquiera entre CSV, Excel `.xlsx` y query. Las queries se prueban con H2, una base de práctica en memoria.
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

`test` corre las pruebas. `package` también las corre y además genera `target/comparador.jar`.

En CMD se puede escribir `mvnw.cmd test`; en Linux o macOS, `./mvnw test`.

## Ejecutar

```
java -jar target/comparador.jar mi-config.yml
```

Las rutas relativas parten de la carpeta donde se ejecuta el comando.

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

### Fechas

Con `type: date`, `05/03/2026` y `2026-03-05` son iguales, y la hora se ignora. `dateFormat` indica cómo escribe las fechas cada lado:

- `dd/MM/yyyy` exige dos dígitos. Si el reporte trae `5/3/2026`, usa `d/M/yyyy`.
- El formato `2026-03-05` se acepta siempre.
- Una fecha que no existe, como `31/02/2026`, se reporta como "Fecha inválida".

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
- Los identificadores deben venir como texto. Si la base guarda el DNI como número, perdió los ceros iniciales y saldrá como diferencia.
- `NULL` equivale a vacío.
- Los nombres de columna son los que devuelve la base, casi siempre en mayúsculas.

En las rutas de Windows usa `/` en vez de `\`.

También lee archivos exportados de un AS/400: con espacios de relleno, una coma final en la cabecera y la marca de fin de archivo `0x1A`.

## Resultado

La consola muestra un resumen sin identificadores. En la carpeta de reportes se guardan dos archivos:

- `<name>_<AAAAMMDD_HHMMSS>.txt`: el mismo resumen, para adjuntar como evidencia.
- `<name>_<AAAAMMDD_HHMMSS>.csv`: el detalle de cada problema. Incluye la clave del registro, así que trátalo con el mismo cuidado que los datos originales.

| Código de salida | Significado |
|---|---|
| `0` | CUADRA |
| `1` | NO CUADRA |
| `2` | Error: la comparación no se pudo completar, o ningún lado tiene registros |

## Datos

Todos los datos de ejemplo y de pruebas son inventados. Las carpetas `data/` y `reports/` y los archivos `*.local.yml` no se suben a Git.
