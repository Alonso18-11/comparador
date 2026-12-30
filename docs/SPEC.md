# SPEC — Comparador de datos para QA

## 1. Problema

En QA comparo a mano dos fuentes de datos para confirmar que cuadran:

- Un archivo nuevo contra el original del que sale (ejemplo: `NUEVO.CSV` contra `ORIGINAL.CSV`, ambos con DNI y monto de cuota).
- El mismo archivo antes y después de un pase a producción, para confirmar que no cambió (regresión).
- Un reporte contra el resultado de una query (etapa 2).

Hoy lo hago en Excel con BUSCARV y sumas. Tarda entre 15 y 40 minutos por archivo y es fácil equivocarse.

## 2. Alcance por etapas

| Etapa | Qué incluye | Estado |
|---|---|---|
| 1 | CSV contra CSV, por línea de comandos, con reporte | **Terminada** |
| 2 | CSV contra resultado de una query por JDBC (base local de práctica) | **Terminada** (sección 8) |
| 3 | Leer Excel `.xlsx`, comparar fechas y aceptar montos con separador de miles | **Terminada** (sección 9) |
| 4 | Filas que no son registros, totales de varias columnas y resultado en Excel | **Terminada** (sección 10) |
| 5 | Generar la configuración, CSV irregulares, valores equivalentes y varias hojas | **Terminada** (sección 11) |
| 6 | Ceros iniciales perdidos, fechas en la clave y mejoras de `init` | **Terminada** (sección 12) |
| 7 | Interfaz de escritorio en JavaFX, solo con archivos | **Terminada** (sección 13) |
| 8 | Avisar cuando una columna de montos tiene valores que no lo son | **Hacer ahora** (sección 14) |
| 9 | Uso en el banco contra el ambiente de pruebas | Fuera de este repositorio |

## 3. Etapa 1 — Comportamiento

### 3.1 Entrada

Un archivo de configuración YAML, por ejemplo `examples/example.yml`:

```yaml
name: "Nuevo contra original"
left:
  path: "examples/left.csv"
  delimiter: ","
  encoding: "UTF-8"
  header: true
right:
  path: "examples/right.csv"
  delimiter: ","
  encoding: "UTF-8"
  header: true
key:                      # una o más columnas que identifican el registro
  left: ["DNI"]
  right: ["DNI"]
compare:                  # columnas a comparar, emparejadas por posición
  - left: "MONTO"
    right: "MONTO"
    type: amount          # amount | text
    tolerance: 0.01       # solo para amount
totals:                   # columnas de monto que se suman en cada lado
  left: "MONTO"
  right: "MONTO"
report:
  path: "reports/"
```

Ejecución: `java -jar comparador.jar examples/example.yml`

Las columnas de los dos archivos pueden tener nombres distintos. Por eso la configuración dice cuál corresponde a cuál.

### 3.2 Lo que debe detectar

1. **Solo en izquierda:** claves que están en el archivo izquierdo y no en el derecho.
2. **Solo en derecha:** al revés.
3. **Diferencias:** claves en ambos lados con algún valor distinto, indicando la columna, el valor izquierdo y el valor derecho.
4. **Claves duplicadas** dentro de un mismo archivo. Es un error de datos: se reporta y no se compara esa clave.
5. **Totales:** cantidad de registros y suma de la columna de montos de cada lado.

### 3.3 Salida

- En consola: un resumen corto y el resultado final, **`CUADRA`** o **`NO CUADRA`**.
- Un archivo `reports/<name>_<AAAAMMDD_HHMMSS>.csv` con el detalle de las diferencias (tipo, clave, columna, valor izquierdo, valor derecho).
- Un archivo `reports/<name>_<AAAAMMDD_HHMMSS>.txt` con el resumen, listo para adjuntar como evidencia.
- Código de salida del proceso: `0` si cuadra, `1` si no cuadra, `2` si hubo un error (archivo no encontrado, columna inexistente, configuración inválida, ningún registro para comparar).

`CUADRA` significa: cero registros solo en un lado, cero diferencias, cero claves duplicadas, y totales iguales dentro de la tolerancia.

Si todos los registros coinciden pero los totales superan la tolerancia (muchas diferencias pequeñas que se acumulan), el resultado es `NO CUADRA` y el resumen explica que la diferencia está solo en los totales.

Si ninguno de los dos archivos tiene registros, no hay nada que comparar: es un error (código `2`), nunca `CUADRA`. Si solo uno no tiene registros, el resultado es `NO CUADRA`.

### 3.4 Reglas de comparación

- Identificadores y columnas `text`: comparación de texto exacta, después de recortar espacios. Los ceros iniciales importan.
- Columnas `amount`: se convierten a `BigDecimal` y se comparan con la tolerancia. Una diferencia exactamente igual a la tolerancia cuenta como igual. Solo se acepta punto decimal: un monto con coma (`1,234.50` o `736,20`) es inválido, no se adivina qué significa, salvo que se configure `thousandsSeparator` (sección 9.4). Un monto que no se puede convertir es un error de datos y se reporta con su clave.
- Valores vacíos: vacío contra vacío es igual; vacío contra un valor es diferencia.
- Clave vacía (todas sus columnas en blanco): es un error de datos. Se reporta con su fila, no se compara y el resultado es `NO CUADRA`.
- Filas completamente vacías al final del archivo se ignoran.
- Una fila con más o menos valores que la cabecera detiene la comparación con un error (código `2`) que indica el archivo y la fila, porque las columnas podrían estar corridas.
- Excepción, para archivos exportados de un AS/400: si la cabecera termina en coma, su columna final sin nombre se descarta. Las filas pueden traer esa columna vacía o no traerla, pero todas igual. Si alguna fila tiene un dato ahí, es un error (código `2`) que indica el archivo y la fila.
- La marca de fin de archivo (carácter `0x1A`) se ignora solo si es lo último del archivo. En otro lugar se trata como un dato.
- Los nombres de columna de la cabecera también se recortan.
- Una opción desconocida o mal escrita en el YAML (`tolerancia` en vez de `tolerance`) es un error de configuración (código `2`). No se ignora.
- Mensajes de error claros y en español, que digan qué archivo, qué fila y qué columna.

## 4. Casos que deben probarse (JUnit)

| # | Caso | Esperado |
|---|---|---|
| 1 | Dos archivos idénticos | CUADRA |
| 2 | Un registro de más en la derecha | NO CUADRA, 1 "solo en derecha" |
| 3 | Un registro de menos en la derecha | NO CUADRA, 1 "solo en izquierda" |
| 4 | Mismo DNI con monto distinto | NO CUADRA, 1 diferencia con ambos valores |
| 5 | `736.2` contra `736.20` | Iguales |
| 6 | Diferencia menor que la tolerancia (`493.25` contra `493.254`) | Iguales |
| 7 | DNI `04172893` contra `4172893` | **Distintos** (no se pierde el cero) |
| 8 | Espacios alrededor de los valores | Se ignoran |
| 9 | Clave duplicada en un archivo | Se reporta como error de datos |
| 10 | Monto no numérico (`ABC`) | Error de datos con su clave y fila |
| 11 | Columna configurada que no existe en el archivo | Error de configuración, código de salida 2 |
| 12 | Archivo inexistente | Error claro, código de salida 2 |
| 13 | Nombres de columna distintos en cada lado | Se emparejan según la configuración |
| 14 | Archivos con separador `;` configurado | Se leen bien |
| 15 | Filas vacías al final | Se ignoran |
| 16 | Totales: cantidad y suma correctas en el resumen | Coinciden con lo calculado a mano |
| 17 | Diferencia exactamente igual a la tolerancia (`100.00` contra `100.01`), en un registro o en los totales | Iguales |
| 18 | Diferencias dentro de la tolerancia cuya suma la supera | NO CUADRA, sin diferencias listadas y con una nota que lo explica |
| 19 | Los dos archivos sin registros (solo cabecera) | Error claro, código de salida 2 |
| 20 | Clave vacía en un archivo | NO CUADRA, se reporta como error de datos con su fila |
| 21 | Fila con valores de más o de menos | Error con archivo y fila, código de salida 2 |
| 22 | Monto con coma (`1,234.50`, `736,20`) | Error de datos, aunque sea igual en los dos lados |
| 23 | Opción mal escrita en el YAML | Error de configuración que la nombra, código de salida 2 |
| 24 | AS/400: cabecera y filas con coma final (4 comas cada una) y `0x1A` al final | Se lee bien |
| 25 | AS/400: coma final solo en la cabecera (4 comas, y 3 en las filas) y `0x1A` al final | Se lee bien |
| 26 | Dato en la columna final sin nombre | Error con archivo y fila, código de salida 2 |
| 27 | Marca `0x1A` al final y en medio del archivo | Se ignora al final; en medio es un error |

## 5. Datos de ejemplo

Crear en `examples/` dos CSV **inventados** de unas 15 filas con este formato:

```
No,DNI,MONTO,OBSERVACIONES
1,04172893,493.25,
2,31860427,974.27,
```

Los DNI deben ser inventados. Incluir varios que empiecen con `0`. El archivo derecho debe tener, a propósito, una fila de más, una de menos y un monto distinto, para que el ejemplo muestre un `NO CUADRA` con algo que ver.

## 6. Orden de trabajo sugerido

1. Proyecto Maven, `.gitignore`, `README.md` inicial. Compila y corre un test vacío.
2. Lectura de CSV según la configuración (pruebas 8, 12, 14, 15).
3. Indexado por clave y detección de duplicados (prueba 9).
4. Comparación de claves (pruebas 1, 2, 3).
5. Comparación de valores de texto y monto (pruebas 4, 5, 6, 7, 10, 13).
6. Totales (prueba 16).
7. Configuración YAML y validación (prueba 11).
8. Reportes y códigos de salida.
9. Datos de ejemplo y ejecución de punta a punta documentada en el README.

## 7. Fuera de alcance (etapa 1)

- Bases de datos y JDBC.
- Comparar PDF o Excel `.xlsx`.
- Interfaz gráfica.
- Comparar más de dos archivos a la vez.

## 8. Etapa 2 — Comparar contra una query

Un lado de la comparación (o los dos) puede ser el resultado de una query en vez de un CSV. Las claves, tolerancias, totales, reportes y códigos de salida funcionan igual que en la etapa 1.

La base de práctica es H2, en memoria y en modo de compatibilidad con DB2. No hay que instalar nada.

### 8.1 Entrada

```yaml
right:
  type: query                       # csv | query; por defecto csv
  url: "jdbc:h2:mem:practica"
  user: "qa"                        # opcional
  passwordEnv: "COMPARADOR_DB_PASSWORD"   # opcional: nombre de la variable de entorno
  queryFile: "examples/cuotas.sql"
```

Las configuraciones de la etapa 1 siguen funcionando sin cambios, porque `type` es opcional.

### 8.2 Reglas de datos

- El DNI y las columnas de texto se leen como texto. Si la base guarda el DNI como número, el cero inicial ya se perdió: sale como diferencia y la herramienta no lo completa. Se corrige en la query.
- Las columnas numéricas se leen como `BigDecimal`, nunca como `double`.
- `NULL` equivale a un valor vacío.
- Los nombres de columna son los que devuelve la base. Muchas bases los devuelven en mayúsculas.
- La "fila" de un registro es su posición en el resultado, empezando en 1.

### 8.3 Reglas de seguridad

- La contraseña nunca se escribe en el YAML, ni como opción ni dentro de `url`. Solo se escribe el nombre de la variable de entorno que la contiene.
- Solo se ejecuta una sentencia, y debe empezar con `SELECT` o `WITH`. Cualquier otra se rechaza sin ejecutarla.
- La conexión se abre como solo lectura y nunca confirma cambios. Aun así, se debe usar un usuario de base de datos sin permisos de escritura.
- Los mensajes y reportes no muestran la contraseña ni la `url`. El resumen identifica la fuente por su `queryFile`.
- Los errores de conexión y de SQL usan el código de salida `2`.

### 8.4 Casos que deben probarse (JUnit)

| # | Caso | Esperado |
|---|---|---|
| 28 | CSV contra una query con los mismos datos | CUADRA |
| 29 | Un monto distinto entre el CSV y la query | NO CUADRA, 1 diferencia con ambos valores |
| 30 | `NULL` en la base contra vacío en el CSV | Iguales |
| 31 | DNI `04172893` guardado como texto y guardado como número | Como texto, igual al CSV; como número, distinto |
| 32 | Monto `DECIMAL` `736.20` en la base contra `736.2` en el CSV | Iguales |
| 33 | La variable de `passwordEnv` no existe | Error que nombra la variable, código de salida 2 |
| 34 | Contraseña escrita en el YAML | Error que no la muestra, código de salida 2 |
| 35 | Archivo SQL con `DELETE`, o con dos sentencias | Error, código de salida 2, y los datos no cambian |
| 36 | Query con error (tabla inexistente) | Error que indica el archivo SQL, código de salida 2 |
| 37 | No se puede conectar a la base | Error sin contraseña ni `url`, código de salida 2 |
| 38 | Query sin registros | Contra un CSV con registros, NO CUADRA; contra uno sin registros, código de salida 2 |
| 39 | `queryFile` inexistente | Error claro, código de salida 2 |

### 8.5 Orden de trabajo

1. Permitir otra fuente además del CSV, sin cambiar el comportamiento actual.
2. Leer el resultado de una query (casos 30, 31, 32, 36, 37).
3. Configuración YAML y seguridad (casos 33, 34, 35, 39).
4. Comparación completa (casos 28, 29, 38).
5. Base de práctica con datos inventados, ejemplo y README.

### 8.6 Fuera de alcance (etapa 2)

- Conectarse a bases reales del banco.
- Incluir drivers distintos de H2.
- Ejecutar sentencias que modifiquen datos.

## 9. Etapa 3 — Comparar reportes de Excel

Cualquiera de los dos lados puede ser un archivo `.xlsx`. Se puede comparar contra un CSV, una query u otro Excel. El objetivo es no tener que preparar el reporte a mano antes de compararlo.

Los archivos se leen con Apache POI. Nunca se modifican.

### 9.1 Entrada

```yaml
left:
  type: excel                 # csv | query | excel; por defecto csv
  path: "data/reporte.xlsx"
  sheet: "Cuotas"             # opcional si el archivo tiene una sola hoja
  firstRow: 3                 # opcional, por defecto 1: fila de Excel donde empieza la tabla
  header: true                # opcional, por defecto true: si firstRow es la cabecera
  totalLabel: "TOTAL"         # opcional: texto con el que empieza la fila de totales
  thousandsSeparator: ","     # opcional: solo si los montos vienen como texto con separador de miles
  dateFormat: "dd/MM/yyyy"    # opcional, este es el valor por defecto: formato de las fechas que son texto
compare:
  - left: "MONTO"
    right: "IMPORTE"
    type: amount
  - left: "FECHA"
    right: "FECHA_PAGO"
    type: date                # amount | text | date
```

Las tres formas en que puede empezar un reporte:

| El reporte tiene | Configuración |
|---|---|
| Cabecera en la fila 1 | Nada: es el valor por defecto |
| Título encima y cabecera en la fila 3 | `firstRow: 3` |
| Solo datos, sin título ni cabecera | `header: false`; las columnas se llaman `"1"`, `"2"`, `"3"`... |

`thousandsSeparator` y `dateFormat` también se pueden usar en un CSV y en una query.

### 9.2 Lectura de la hoja

- Si el archivo tiene varias hojas y no se indica `sheet`, es un error (código `2`) que lista sus nombres. No se elige una sin avisar.
- La "fila" de los reportes es el número de fila que muestra Excel.
- Se leen también las filas y columnas ocultas o filtradas, porque siguen siendo datos.
- Una celda que falta equivale a un valor vacío. Un dato en una columna sin nombre en la cabecera es un error (código `2`) que indica la fila.
- Las filas vacías se tratan igual que en un CSV: al final se ignoran; en medio son claves vacías.
- Con `totalLabel`, la fila cuya primera celda con datos empieza con ese texto (sin distinguir mayúsculas) no se compara ni se suma. Si no existe, no pasa nada, porque no todos los reportes la traen. Si hay datos después de ella, es un error (código `2`): podrían quedar registros sin comparar.
- Sin `totalLabel`, la fila de totales se trata como un registro más.

### 9.3 Valores de las celdas

- Una celda de texto se lee tal cual, sin los espacios de los extremos. Se quita también el espacio "duro" (`U+00A0`), que Excel muestra igual que uno normal.
- Una celda numérica se lee como `BigDecimal`, con el valor guardado y no con el que se ve en pantalla: si se guardó `1200.349` y se ve `1200.35`, se compara `1200.349`. Se redondea a 15 dígitos significativos, que es la precisión de Excel.
- Un DNI guardado como número ya perdió el cero inicial: sale como diferencia y la herramienta no lo completa.
- Una celda con formato de fecha se lee como `2026-03-05`, o `2026-03-05 14:30:00` si tiene hora.
- De una fórmula se usa el último resultado guardado; la herramienta no recalcula. Si no hay resultado guardado, es un error (código `2`) que indica la celda.
- Un error de Excel (`#N/A`, `#REF!`) se lee como ese texto. En una columna de monto o de fecha se reporta como inválido.

### 9.4 Montos que vienen como texto

- `1200.35` guardado como texto y `1200.35` guardado como número son iguales.
- Un texto con separador de miles (`1,200.35`) solo se acepta si se configura `thousandsSeparator`, y solo si los grupos son de tres dígitos: `12,00.35` y `736,20` siguen siendo inválidos.
- `thousandsSeparator` solo admite la coma. El punto decimal no cambia.
- Un monto con símbolo de moneda u otro texto (`S/ 1200.35`) se reporta como monto inválido, con su clave y su fila.

### 9.5 Fechas

- Una columna `date` compara el día, el mes y el año. La hora se ignora; si importa, se usa `text`.
- Una fecha de texto se lee con `dateFormat`. También se acepta siempre `2026-03-05`, porque no es ambigua.
- No se adivina el orden: con `dd/MM/yyyy`, `05/03/2026` es 5 de marzo.
- Una fecha que no se puede leer o que no existe (`31/02/2026`) se reporta como "Fecha inválida", con su clave y su fila, y el resultado es `NO CUADRA`.
- Vacío contra vacío es igual; vacío contra una fecha es diferencia.

### 9.6 Archivos que no se pueden leer

Son errores claros con código `2`: el formato antiguo `.xls`, un archivo con contraseña, uno dañado, uno que no es Excel y una hoja que no existe.

### 9.7 Tamaño

Los reportes van de cero a miles de filas o más. Debe poder comparar 100 000 filas sin configurar memoria adicional.

### 9.8 Casos que deben probarse (JUnit)

| # | Caso | Esperado |
|---|---|---|
| 40 | Excel contra un CSV con los mismos datos | CUADRA |
| 41 | Cabecera en la fila 1; título encima; sin título ni cabecera | Los tres se leen bien, con la fila real de Excel en el detalle |
| 42 | Varias hojas sin indicar `sheet`; hoja que no existe | Error que lista las hojas, código de salida 2 |
| 43 | Fila de totales con `totalLabel`; reporte sin ella | No se compara ni se suma; sin ella, se lee igual |
| 44 | Datos después de la fila de totales | Error con la fila, código de salida 2 |
| 45 | DNI `04172893` guardado como texto y como número | Como texto, igual; como número, distinto |
| 46 | Monto `1200.35` guardado como número y como texto | Iguales |
| 47 | Texto `1,200.35` con `thousandsSeparator` y sin él | Con él, igual a `1200.35`; sin él, monto inválido |
| 48 | `12,00.35`, `736,20` y `S/ 1200.35`, aun con `thousandsSeparator` | Monto inválido con su clave y fila |
| 49 | Fecha como texto `05/03/2026`, celda de fecha y `2026-03-05` | Iguales |
| 50 | Fechas distintas | NO CUADRA, 1 diferencia con ambos valores |
| 51 | `31/02/2026` y un texto que no es fecha | Fecha inválida con su clave y fila |
| 52 | Texto con espacios normales y espacio duro en los extremos | Se ignoran |
| 53 | Fórmula con resultado guardado, sin él y con `#N/A` | Se usa el resultado; sin él, error con código 2; `#N/A` es monto inválido |
| 54 | Filas y columnas ocultas | Se leen |
| 55 | Dato en una columna sin nombre | Error con la fila, código de salida 2 |
| 56 | Excel sin registros | Contra uno con registros, NO CUADRA; contra uno sin registros, código de salida 2 |
| 57 | `.xls`, con contraseña, dañado o que no es Excel | Error claro, código de salida 2 |
| 58 | 100 000 filas | Termina bien con la memoria por defecto |

### 9.9 Orden de trabajo

1. Montos con separador de miles (casos 47 y 48), en CSV.
2. Columnas `date` (casos 49, 50 y 51), en CSV y query.
3. Leer una hoja de Excel (casos 41, 45, 46, 52, 53, 54, 55 y 57).
4. Hojas, fila de totales y configuración YAML (casos 42, 43 y 44).
5. Comparación completa y tamaño (casos 40, 56 y 58), más los casos 47 a 51 con Excel.
6. Ejemplo con un Excel inventado y README.

### 9.10 Fuera de alcance (etapa 3)

- Leer `.xls`, `.xlsm`, PDF o archivos con contraseña.
- Recalcular fórmulas.
- Comparar colores, formatos o comentarios de las celdas.
- Detectar sola dónde empieza la tabla.
- Comparar varias hojas en una sola ejecución.

## 10. Etapa 4 — Reportes con cualquier forma y resultado en Excel

Cada reporte es distinto: algunos traen totales o notas arriba, en medio o debajo de los datos. El objetivo es poder compararlos sin editarlos, y revisar el resultado en Excel.

### 10.1 Entrada

```yaml
left:
  type: excel
  path: "data/reporte.xlsx"
  skipRows: ["TOTAL", "SUBTOTAL", "Generado el"]   # opcional, solo para excel
totals:                       # una columna, como hasta ahora, o una lista de cualquier tamaño
  - left: "CAPITAL"
    right: "CAPITAL"
  - left: "INTERES"
    right: "INTERES"
report:
  path: "reports/"
  excel: true                 # opcional, por defecto false: agrega el resultado en Excel
```

Las configuraciones anteriores siguen funcionando sin cambios.

### 10.2 Filas que no son registros (`skipRows`)

- Se ignora toda fila cuya primera celda con datos empieza con alguno de los textos, sin distinguir mayúsculas. Puede estar en cualquier lugar de la tabla y repetirse.
- También se ignoran las filas vacías seguidas que están justo antes o después de una fila ignorada, porque los reportes suelen separar así los subtotales. Una fila vacía entre dos registros se sigue reportando como clave vacía.
- No se ignora nada más. Cualquier otra fila se trata como registro, así que una nota inesperada aparece en el resultado y no se pierde en silencio.
- El resumen muestra cuántas filas se ignoraron en cada lado, incluidas las vacías. Si es un número inesperado, algún texto de la lista coincide con registros reales.
- La cabecera nunca se ignora. Lo que está antes de `firstRow` se sigue ignorando sin contarse.
- `totalLabel` no cambia: exige que no haya datos después. Si se usan los dos, `skipRows` se aplica primero.

### 10.3 Totales de varias columnas

- `totals` acepta una lista de cualquier tamaño. Cada par de columnas se suma y se compara por separado, con la tolerancia que tenga en `compare` o la de por defecto.
- Si algún total supera su tolerancia, el resultado es `NO CUADRA`.
- Con varios pares, el resumen muestra una línea por par, con el nombre de sus columnas. Con uno solo, se ve igual que hasta ahora.
- La nota que explica una diferencia solo en los totales nombra las columnas que no coinciden.
- Un par repetido en la lista es un error de configuración (código `2`).

### 10.4 Resultado en Excel

Con `excel: true` se genera además `<name>_<AAAAMMDD_HHMMSS>.xlsx`, con dos hojas:

- **Resumen:** el mismo contenido del archivo `.txt`.
- **Registros:** todos los registros de los dos lados, uno por fila, con el filtro de Excel activado y la cabecera fija.

Columnas de la hoja Registros: estado, clave, fila en la izquierda, fila en la derecha y, por cada columna de `compare`, el valor izquierdo junto al derecho.

| Estado | Cuándo |
|---|---|
| `Igual` | Todas las columnas comparadas coinciden |
| `Diferencia` | Alguna columna no coincide; esas celdas se resaltan |
| `Solo en izquierda` / `Solo en derecha` | La clave no está en el otro lado |
| `Clave duplicada` / `Clave vacía` | Una línea por cada fila donde aparece |
| `Valor inválido` | Tiene un monto o una fecha inválidos; esas celdas se resaltan |

- Los registros con problemas van primero y los iguales después, cada grupo en el orden de su archivo.
- Si un registro tiene un valor inválido y además una diferencia, su estado es `Valor inválido` y se resaltan todas las celdas con problemas.
- Las claves, los textos y las fechas se escriben como texto, para conservar los ceros iniciales. Los montos válidos se escriben como número.
- Solo incluye la clave y las columnas de `compare`. Las demás columnas del reporte no se copian.
- Este archivo contiene datos de todos los registros, no solo de los que tienen problemas. Por eso hay que pedirlo con `excel: true`, y el resumen en consola lo advierte.
- No reemplaza a los archivos `.txt` y `.csv`. Nunca sobrescribe un archivo anterior.
- Si los registros no caben en una hoja de Excel (1 048 576 filas), es un error (código `2`) que lo explica.

### 10.5 Casos que deben probarse (JUnit)

| # | Caso | Esperado |
|---|---|---|
| 59 | Total arriba de los datos, subtotales en medio y nota debajo, con `skipRows` | Se comparan solo los registros, con su fila real |
| 60 | Las mismas filas sin `skipRows` | Se reportan, no se pierden |
| 61 | Cantidad de filas ignoradas | Aparece en el resumen de cada lado |
| 62 | `skipRows` junto con `totalLabel` | La nota se ignora; un registro después del total sigue siendo un error |
| 63 | Tres columnas en `totals`, todas iguales | CUADRA, con tres líneas de suma |
| 64 | Tres columnas en `totals`, una distinta | NO CUADRA, y la nota nombra esa columna |
| 65 | `totals` con una sola columna, sin lista | Igual que en las etapas anteriores |
| 66 | Lista con un par repetido o incompleto | Error de configuración, código de salida 2 |
| 67 | Sin `excel` o con `excel: false` | No se genera el `.xlsx` |
| 68 | Un registro de cada estado | Cada uno con su estado y sus filas, con los problemas primero |
| 69 | Celdas distintas o inválidas | Resaltadas; las demás, no |
| 70 | DNI `04172893` y monto `1200.35` en el resultado | El DNI como texto con su cero; el monto como número |
| 71 | Columnas que no están en `key` ni en `compare` | No aparecen en el resultado |
| 72 | Texto que empieza con `=` | Se escribe como texto, no como fórmula |
| 73 | Resultado en Excel que ya existe | Error, código de salida 2, y el anterior no cambia |
| 74 | 100 000 filas con resultado en Excel | Termina bien con la memoria por defecto |
| 75 | Filas vacías junto a una fila ignorada, y entre dos registros | Las primeras se ignoran y se cuentan; la otra se reporta |

### 10.6 Orden de trabajo

1. `skipRows` (casos 59 a 62 y 75).
2. Totales de varias columnas (casos 63 a 66).
3. Resultado en Excel: contenido y estados (casos 68, 70, 71 y 72).
4. Resaltado, configuración y tamaño (casos 67, 69, 73 y 74).
5. Ejemplo y README.

### 10.7 Fuera de alcance (etapa 4)

- `skipRows` en CSV o query.
- Elegir colores, columnas u orden del Excel de resultado.
- Comparar el total escrito en el reporte con la suma de sus registros.
- Detectar sola qué filas no son registros.

## 11. Etapa 5 — Adaptarse a cualquier reporte

El objetivo es que un reporte nuevo se pueda comparar solo con configuración, y que esa configuración no haya que escribirla desde cero. Si la herramienta no entiende algo, se detiene y lo dice: nunca da un `CUADRA` falso.

Las configuraciones anteriores siguen funcionando sin cambios.

### 11.1 CSV irregulares

`firstRow`, `skipRows` y `totalLabel` también se pueden usar en un CSV, con las mismas reglas que en Excel (secciones 9.2 y 10.2):

```yaml
left:
  path: "data/reporte.csv"
  firstRow: 3
  skipRows: ["SUBTOTAL", "Generado el"]
  totalLabel: "TOTAL"
```

- Las filas anteriores a `firstRow`, las ignoradas y la de totales pueden tener cualquier cantidad de valores. Los registros deben seguir teniendo la misma cantidad que la cabecera.
- El detalle muestra la fila real del archivo.
- En una query no se admiten: es un error de configuración (código `2`). Ahí se resuelve en el SQL.

### 11.2 Generar la configuración

```
java -jar comparador.jar init <izquierda> <derecha> <salida.yml>
```

Lee dos archivos, CSV o `.xlsx`, y escribe un **borrador** de la configuración. No compara: la persona revisa el borrador y después ejecuta la comparación como siempre. Usa solo reglas, sin servicios externos: ningún dato sale del equipo.

Lo que detecta de cada archivo, leyendo todas sus filas:

- El tipo, por su contenido y no por su extensión.
- En un CSV, el separador (coma, punto y coma, tabulación o `|`) y la codificación (UTF-8 o, si no lo es, `windows-1252`).
- La fila donde empieza la tabla y si tiene cabecera.
- Las filas que empiezan con `TOTAL` o `SUBTOTAL`, que propone en `skipRows`. De otras filas sospechosas solo indica el número, en un comentario.
- Si un Excel tiene varias hojas, es un error (código `2`) que las lista. Se elige una con `reporte.xlsx#Cuotas`.

Cómo propone las columnas:

- **Clave:** la menor combinación de columnas, hasta tres, que no está vacía, casi no se repite y tiene más valores en común entre los dos lados. "Casi" significa hasta un 5 % de claves repetidas, o una sola en archivos pequeños: un duplicado puede ser justo el error que se busca. Si hay repetidas, un comentario lo advierte.
- Si la misma clave se repite en los **dos** lados, lo más probable es que falte una columna, como el número de cuota. En ese caso prefiere una combinación mayor que no se repita.
- Una clave es confiable si al menos la mitad de sus valores están en los dos lados. Una columna de montos nunca se propone como clave.
- Una columna que solo numera las filas (1, 2, 3...) nunca se propone como clave, porque coincide aunque los registros sean otros. Tampoco se propone para comparar, y un comentario lo indica.
- **Columnas a comparar:** primero empareja las que se llaman igual, sin distinguir mayúsculas, tildes, espacios ni signos. Después, las que tienen el mismo valor en al menos el 80 % de las claves en común. Un comentario indica cuáles se emparejaron por sus valores. En archivos grandes basta con 5 000 claves repartidas por todo el archivo.
- **Tipo:** `amount` o `date` si al menos el 95 % de los valores lo son. Un número con ceros iniciales, o una columna que solo tiene enteros, se propone como `text`, que es lo más estricto.
- **Formato de los montos:** `thousandsSeparator` en el lado que tenga montos como `1,301.90`.
- **Formato de las fechas:** `dateFormat` en el lado que tenga fechas de texto, según el formato que lea más valores. Si podrían ser día/mes o mes/día, propone día/mes y un comentario lo advierte.
- **Totales:** todas las columnas `amount`.
- Las columnas sin pareja se listan en un comentario, para que no queden sin comparar sin que se note.

Reglas del borrador:

- Si no encuentra una clave confiable, deja `key` vacío y lo avisa. Esa configuración no se puede ejecutar hasta completarla.
- Contiene nombres de columnas, números de fila y opciones, pero nunca valores de los registros.
- `excel` queda en `false`.
- Nunca sobrescribe un archivo: si la salida ya existe, es un error (código `2`).
- Termina con código `0` si escribió el borrador y `2` si hubo un error. La consola recuerda revisar la clave antes de comparar.

### 11.3 Valores equivalentes

```yaml
compare:
  - left: "ESTADO"
    right: "EST"
    type: text
    equivalents:                    # opcional, solo para text
      - ["VIGENTE", "VIG"]
      - ["CANCELADO", "CAN", "C"]
```

- Dos valores del mismo grupo son iguales. Los que no están en ningún grupo se comparan como hasta ahora.
- El texto debe ser exacto después de recortar espacios: `Vig` no es `VIG`.
- No se puede usar en la clave ni en columnas `amount` o `date`.
- Un valor repetido, en el mismo grupo o en dos distintos, o un grupo con un solo valor, es un error de configuración (código `2`).
- El resumen muestra cuántos valores se aceptaron por equivalencia, para que no pasen en silencio.
- Los reportes muestran el valor original de cada lado.

### 11.4 Varias hojas como una sola tabla

```yaml
left:
  type: excel
  path: "data/reporte.xlsx"
  sheets: ["Enero", "Febrero"]      # o "*" para todas
```

- `sheets` y `sheet` no se pueden usar juntos.
- `firstRow`, `header`, `skipRows` y `totalLabel` se aplican igual a cada hoja.
- Todas deben tener las mismas columnas, aunque estén en otro orden. Si a una le falta o le sobra alguna, es un error (código `2`) que indica la hoja y la columna. Con `header: false`, deben tener la misma cantidad.
- `"*"` incluye las hojas ocultas y omite las que solo tienen un gráfico.
- La fila se muestra con su hoja, por ejemplo `Enero!24`.
- Una clave que está en dos hojas es una clave duplicada.
- El resumen muestra los registros leídos de cada hoja.

### 11.5 Casos que deben probarse (JUnit)

| # | Caso | Esperado |
|---|---|---|
| 76 | CSV con título, subtotales, nota y total, configurado | Se comparan solo los registros, con su fila real |
| 77 | El mismo CSV sin configurar esas opciones | Error o registros reportados, nunca `CUADRA` |
| 78 | Registro con valores de menos en un CSV con `skipRows` | Error con archivo y fila, código de salida 2 |
| 79 | `firstRow`, `skipRows` o `totalLabel` en una query | Error de configuración, código de salida 2 |
| 80 | `init` con dos CSV: uno con coma y UTF-8, otro con `;` y `windows-1252` | El borrador tiene los dos formatos correctos |
| 81 | `init` con un Excel con título y subtotales | Propone `firstRow` y `skipRows` |
| 82 | Clave de una columna, de dos, y con un duplicado | Propone la correcta; con el duplicado, lo advierte |
| 83 | Columna que solo numera las filas | No se propone como clave |
| 84 | Ninguna clave confiable | `key` vacío, aviso, y la comparación termina con código 2 |
| 85 | Columnas con el mismo nombre escrito distinto, y con otro nombre pero los mismos valores | Se emparejan; las segundas, con un comentario |
| 86 | Columna sin pareja | Aparece en un comentario |
| 87 | Columnas de montos, fechas, enteros y códigos con ceros iniciales | `amount`, `date`, `text` y `text` |
| 88 | Contenido del borrador | No tiene valores de los registros |
| 89 | Borrador generado con los CSV de ejemplo, sin cambios, y con el reporte por agencias, agregando a `skipRows` lo que indica el comentario | Encuentra las mismas diferencias que la configuración escrita a mano |
| 90 | El archivo de salida ya existe, o un Excel con varias hojas sin indicar cuál | Error, código de salida 2, y el archivo anterior no cambia |
| 91 | `VIG` contra `VIGENTE`, con `equivalents` y sin él | Con él, iguales y contados en el resumen; sin él, diferencia |
| 92 | Valor fuera de los grupos, y `Vig` contra `VIG` | Diferencia |
| 93 | Valor en dos grupos, grupo de un solo valor, o `equivalents` en `amount` | Error de configuración, código de salida 2 |
| 94 | Dos hojas con las mismas columnas en distinto orden | Se leen como una sola tabla |
| 95 | Hoja con una columna de más o de menos | Error con la hoja y la columna, código de salida 2 |
| 96 | La misma clave en dos hojas | Clave duplicada, con las filas `Enero!5` y `Febrero!9` |
| 97 | `sheets: "*"` con una hoja oculta y una de gráfico | Lee la oculta y omite el gráfico |
| 98 | `sheet` y `sheets` juntos, o una hoja que no existe | Error de configuración, código de salida 2 |
| 99 | `init` con montos como `1,301.90` | Propone `thousandsSeparator` solo en ese lado, y la columna como `amount` |
| 100 | `init` con fechas `5/3/2026`, `03/25/2026` y todas ambiguas | Propone `d/M/yyyy`, `MM/dd/yyyy`, y `dd/MM/yyyy` con una advertencia |
| 101 | `init` con una clave que se repite en los dos lados | Propone una combinación mayor |

### 11.6 Orden de trabajo

1. CSV irregulares (casos 76 a 79).
2. `init`: formato, tabla y filas que no son registros (casos 80, 81, 88 y 90).
3. `init`: clave, columnas y tipos (casos 82 a 87, 89 y 99 a 101).
4. Valores equivalentes (casos 91 a 93).
5. Varias hojas (casos 94 a 98).
6. Ejemplo y README.

### 11.7 Fuera de alcance (etapa 5)

- Inteligencia artificial: la comparación debe ser exacta, repetible y explicable.
- `init` con una query. Se puede exportar su resultado a CSV para generar el borrador y después cambiar ese lado a `query`.
- Leer PDF, imágenes o archivos con contraseña.
- Completar los ceros iniciales de un identificador: podría esconder un error real del reporte.
- Leer `.xls` y texto de ancho fijo. Se evaluará si aparece un reporte que lo necesite.

## 12. Etapa 6 — Problemas frecuentes en reportes reales

Son debilidades encontradas al probar `init` y la comparación con ocho pares de reportes inventados. Las configuraciones anteriores siguen funcionando sin cambios.

### 12.1 Cero inicial perdido

Un DNI `06051236` que pasó por Excel puede llegar como `6051236`. Hoy sale como un registro de menos y otro de más, y las demás diferencias de ese registro quedan ocultas.

- Los identificadores **siguen siendo distintos** y el resultado sigue siendo `NO CUADRA`. La herramienta explica la causa, no la corrige.
- Se emparejan dos claves que están cada una en un solo lado y que son iguales si se quitan los ceros iniciales. Solo cuentan los valores formados por dígitos: `A012` y `A12` no se emparejan.
- Si hay más de una clave posible en cualquiera de los dos lados, no se empareja ninguna y se reportan como hasta ahora. Para eso cuentan todas las claves, también las duplicadas y las que ya coincidieron.
- En una clave de varias columnas, las que no perdieron ceros deben ser iguales.
- El par se reporta una vez, como `Cero inicial perdido`, con la clave de cada lado. Ya no aparece en "Solo en izquierda" ni en "Solo en derecha".
- Sus demás columnas se comparan, y las diferencias se reportan como en cualquier registro.
- En el Excel de resultado es un estado nuevo, `Cero inicial perdido`, en una sola fila con los valores de los dos lados. Tiene prioridad sobre `Diferencia`, pero no sobre `Valor inválido`; las celdas distintas se resaltan igual.
- El resumen muestra la cantidad solo si hay alguno.
- `init` busca la clave sin considerar los ceros iniciales. Si se perdieron en algún lado, un comentario lo advierte.

### 12.2 Fechas en la clave

```yaml
key:
  left: ["DNI", "FECHA"]
  right: ["DOCUMENTO", "FEC_PAGO"]
  types: ["text", "date"]       # opcional, por defecto todas text
```

- Una columna `date` de la clave se compara como fecha, con el `dateFormat` de cada lado: `05/03/2026` y `2026-03-05` son la misma clave. La hora se ignora.
- `types` tiene un valor por cada columna de la clave, y solo admite `text` y `date`. Un monto no puede ser clave.
- Los reportes muestran esa parte de la clave como `2026-03-05`.
- Una fecha inválida en la clave se reporta como "Fecha inválida", y ese registro no se empareja con otro.
- `init` propone `types` cuando la clave necesita una fecha.

### 12.3 Fechas con espacios

Los espacios alrededor de los separadores se ignoran: `2026 - 03 - 05` es `2026-03-05`, y `05 / 03 / 2026` se lee con `dateFormat: "dd/MM/yyyy"`. Vale para la comparación y para `init`.

### 12.4 Fechas ambiguas en `init`

Si las fechas de un lado podrían ser día/mes o mes/día, `init` elige el orden con el que más coinciden con el otro lado, en los registros con la misma clave, y un comentario lo indica. Si no se puede decidir, propone día/mes y lo advierte, como hasta ahora.

### 12.5 Inicio de la tabla en `init`

Un título puede ocupar dos celdas, como `Fecha:` y `05/03/2026`, y parecer un registro en una tabla de dos columnas. Las primeras filas con una etiqueta y un valor no se toman como registros si después hay una fila de solo nombres, seguida de datos. Una etiqueta es un texto con letras; si alguna de esas filas empieza con un número o un código, se considera un registro y nada se descarta.

### 12.6 Casos que deben probarse (JUnit)

| # | Caso | Esperado |
|---|---|---|
| 102 | `06051236` contra `6051236` | NO CUADRA, un "Cero inicial perdido" y ningún "Solo en" |
| 103 | El mismo par, con un monto distinto | Se reporta también la diferencia de monto |
| 104 | `06051236` y `6051236` en el mismo lado | No se empareja; se reporta como hasta ahora |
| 105 | `A012` contra `A12` | No se empareja |
| 106 | Clave de dos columnas: cero perdido en una, y la otra igual o distinta | Se empareja solo si la otra es igual |
| 107 | Cero perdido en el resumen y en el Excel de resultado | Cantidad en el resumen; una sola fila con su estado |
| 108 | `init` cuando todos los DNI perdieron el cero | Propone la clave y lo advierte |
| 109 | Clave con fecha `05/03/2026` contra `2026-03-05`, con `types` y sin él | Con él, la misma clave; sin él, distintas |
| 110 | Fecha inválida en la clave | Se reporta como "Fecha inválida" con su fila |
| 111 | `types` con otra cantidad de valores o con `amount` | Error de configuración, código de salida 2 |
| 112 | `init` con varios pagos por cliente y fechas en distinto formato | Propone cliente y fecha, con `types` |
| 113 | `2026 - 03 - 05` y `05 / 03 / 2026` | Iguales a `2026-03-05` |
| 114 | `init` con fechas ambiguas en un lado, y en los dos | Las decide con el otro lado; si no puede, lo advierte |
| 115 | `init` con título en dos celdas sobre una tabla de dos columnas | Encuentra la cabecera correcta |
| 116 | `init` con registros antes de una fila de solo nombres | No descarta los registros |

### 12.7 Orden de trabajo

1. Cero inicial perdido en la comparación (casos 102 a 107).
2. Fechas con espacios y fechas en la clave (casos 109 a 111 y 113).
3. Mejoras de `init` (casos 108, 112 y 114 a 116).
4. Repetir la prueba con los ocho pares de reportes, ejemplo y README.

### 12.8 Fuera de alcance (etapa 6)

- Aceptar como iguales dos identificadores que se diferencian en los ceros iniciales, o completarlos.
- Fechas en orden año-día-mes. `2026-05-03` siempre es 3 de mayo.
- Comparar como fecha una columna de la clave si el otro lado la tiene como otro tipo de dato.

## 13. Etapa 7 — Interfaz de escritorio

El diseño, los textos y los colores están en [ui/UI.md](ui/UI.md) y en las imágenes de `ui/pantallas/`. Esta sección dice cómo se une con el motor y qué cambia respecto a ese diseño. Si se contradicen, vale esta sección.

### 13.1 Reglas

- La interfaz no repite ni cambia ninguna regla de comparación: arma una `ComparisonConfig`, ejecuta el motor y muestra su `ComparisonResult`.
- La línea de comandos sigue igual: mismos comandos, mensajes, archivos y códigos de salida. `comparador.jar` no incluye JavaFX.
- La interfaz se empaqueta aparte y se abre con `java -jar target/comparador-ui.jar`. Incluye las librerías del sistema operativo donde se compila.
- La lógica de cada pantalla está en clases sin JavaFX, con sus pruebas JUnit.

### 13.2 Cambios en el motor

Ninguno cambia el resultado de una comparación.

| Cambio | Por qué |
|---|---|
| Una clase pública en `draft` que entrega la propuesta como datos | Hoy solo se obtiene como texto de un `.yml` |
| Listar las hojas de un Excel y proponer con varias a la vez | Hoy `init` se detiene si hay más de una. Desde la consola seguirá igual |
| Entregar qué registros perdieron ceros, no solo cuántos | Para `Ver cuáles` |
| Sugerir parejas entre las columnas que quedaron sin comparar | Hoy solo se listan (13.3) |
| Avisar qué parte de la comparación está en curso | Para mostrar las etapas de la pantalla 3 |
| Guardar el Excel de resultado en un archivo elegido | Hoy se guarda junto al `.csv` y al `.txt`, con nombre automático |
| Escribir una `ComparisonConfig` como `.yml` | Para `Guardar configuración` |
| Hacer pública la nota de cuando solo difieren las sumas | Para no escribirla dos veces |

### 13.3 Parejas sugeridas

- Se sugiere una pareja entre dos columnas sin comparar si, en los registros con la misma clave, a cada valor de un lado le corresponde siempre el mismo del otro: `PAGADO` con `PAG`, `PENDIENTE` con `PEN`. Debe haber entre 2 y 20 valores distintos, y cumplirse en al menos el 95 % de los registros. Si casi ningún valor se repite no se sugiere: dos columnas cualquiera coincidirían por azar.
- También si el nombre de una es el comienzo del nombre de la otra, con al menos tres letras: `EST` y `ESTADO`.
- Nunca se agrega sola: es un aviso, y no se compara hasta que la persona acepte. Al aceptarla, sus valores equivalentes se proponen en la lista, a la vista, para que la persona los revise. Si un mismo valor aparece en los dos lados con otro significado (`A` con `B` y `B` con `A`), no se proponen: unirlos aceptaría cualquier cosa.
- Una columna sin pareja posible también se informa: "CLIENTE no se va a comparar".

### 13.4 Diferencias con el diseño

- **Fila que no parece un registro.** El motor ignora filas por el texto con el que empiezan, no por su número. Al ignorarla se usa el texto completo de su primera celda. El aviso muestra ese texto y cuántas filas se van a ignorar: "Se ignorarán 3 filas que empiezan con 'Elaborado por QA'". Si algún registro empieza igual, no se ofrece ignorarla y se explica. Las filas con el mismo texto se preguntan juntas. Sin respuesta, la fila se incluye: nunca se ignora sin decirlo.
- **Subtotales y totales.** `init` ya los ignora. La pantalla 2 lo informa con la cantidad de filas, y el resumen del resultado muestra "Filas ignoradas".
- **Varias hojas.** Si solo una tiene registros, ya sale elegida. Dos hojas se pueden usar juntas si su tabla empieza en la misma fila y tiene las mismas columnas, aunque estén en otro orden. Si no, se explica y no se continúa.
- **Un `.xlsx` que por dentro no es Excel** es un error en la pantalla 1. No se intenta leer como CSV.
- **Fechas ambiguas.** Es un punto más por revisar: "Las fechas de la izquierda se pueden leer de dos formas", con `Día/mes` y `Mes/día`. Sin respuesta se usa día/mes, y la pantalla de resultado lo dice: "Las fechas de la izquierda se leyeron como día/mes, sin confirmar".
- **Clave.** La tabla tiene además `Tipo` (Texto o Fecha), `Quitar` y `Agregar fila`. Sin ellos no se podría completar una clave.
- **Valores equivalentes.** La lista tiene además la columna del reporte a la que pertenecen, porque en el motor son de una sola columna. Una lista común podría aceptar en una columna algo que ahí es un error, y dar un `CUADRA` falso. Los pares con un valor en común forman un solo grupo.
- **Errores.** Los que impiden abrir el archivo (dañado, con contraseña, `.xls`, vacío) salen en la pantalla 1, al elegirlo. Una fila con otra cantidad de valores se descubre al comparar: ese mensaje se muestra arriba en la pantalla 2, sin perder lo hecho.
- **Fila en la tabla de problemas.** Se muestra siempre que se conozca, también en diferencias y ceros perdidos, aunque la imagen tenga una raya. Una clave duplicada muestra todas sus filas.
- **Sumas.** Se suman todas las columnas de tipo Monto. Si se abrió una configuración con otros `totals`, se respetan mientras no se cambien las columnas de monto.
- **Guardar.** Nunca se reemplaza un archivo existente, como en la consola. Windows puede preguntar antes si se quiere reemplazar: aunque se responda que sí, no se guarda, y el mensaje explica que hay que elegir otro nombre. El nombre propuesto lleva fecha y hora.
- **Configuración abierta.** Los archivos se leen con las opciones del `.yml`, sin volver a detectarlas ni preguntar: ya se revisó. Por eso las hojas se muestran, pero no se eligen. Si se busca otro archivo (porque falta, o para repetir la comparación con datos nuevos), se usan las mismas opciones. La pantalla 1 muestra el nombre de la configuración, y `Quitar configuración` vuelve a detectar todo en los mismos archivos. Las rutas relativas parten de la carpeta donde se abrió el programa, como en la consola.
- **Configuración guardada.** Si quedaron fechas ambiguas sin confirmar, lo dice en un comentario. La carpeta de reportes, que solo usa la consola, es `reports/` junto al `.yml`. Usa rutas completas, para que funcione desde cualquier carpeta, y propone un nombre terminado en `.local.yml`, que Git ignora.
- **Opciones que la interfaz no muestra** (separador, codificación, cabecera, primera fila, `totalLabel`): se conservan al abrir y guardar una configuración. Para corregirlas se edita el `.yml`.

### 13.5 Casos que deben probarse (JUnit, sin abrir ventanas)

| # | Caso | Esperado |
|---|---|---|
| 117 | Aceptación con los archivos de cobranzas (UI.md, sección 6) | Los mismos números que por consola |
| 118 | Dos archivos iguales | CUADRA y 0 problemas |
| 119 | Registro con cero perdido y monto distinto | Dos filas en la tabla |
| 120 | Clave duplicada, clave vacía, monto inválido y fecha inválida | Cada uno en su grupo, que solo aparece si hay alguno |
| 121 | Solo difieren las sumas | NO CUADRA, tabla vacía y la nota de la consola |
| 122 | Filtro y búsqueda combinados | Solo las filas que cumplen los dos |
| 123 | Cambiar un archivo o la propuesta después de comparar | El resultado deja de estar disponible |
| 124 | Error al abrir un lado: dañado, con contraseña, `.xls` o vacío | Sale en la pantalla 1 y el otro lado se conserva |
| 125 | Excel con varias hojas: una, dos o ninguna elegida | Se leen las elegidas; con ninguna no se continúa |
| 126 | Configuración guardada desde la interfaz | La consola da el mismo resultado |
| 127 | Cancelar y que el resultado llegue tarde | Se descarta |
| 128 | `ESTADO` y `EST` con valores distintos; columnas sin relación | Sugiere la pareja y sus equivalentes; no sugiere nada |
| 129 | Ignorar filas dudosas; una cuyo texto también inicia un registro | El aviso muestra el texto y la cantidad; en el segundo caso no se ofrece y se explica |
| 130 | Fila dudosa sin responder, con otra cantidad de valores | Error al comparar, con lo hecho intacto |
| 131 | Fechas ambiguas en los dos lados | Se pregunta el orden y se usa el elegido; sin respuesta, día/mes, y el resultado lo dice |
| 132 | Equivalentes de una columna, con el mismo valor en otra | Solo se aplican en la suya |
| 133 | Propuesta incompleta: sin clave, fila a medias, columna repetida o tolerancia no numérica | No compara y dice qué corregir |
| 134 | Abrir una configuración con query, o con un archivo que ya no está | Lo explica; en el segundo caso deja elegir otro |
| 135 | Abrir y guardar una configuración con opciones que la interfaz no muestra | Se conservan |
| 136 | Guardar con el nombre de un archivo que existe | No se reemplaza, y el mensaje explica por qué |

Además, todas las pruebas anteriores siguen pasando.

### 13.6 Orden de trabajo

1. Dependencia, ventana con las tres pestañas, estilo y archivo ejecutable.
2. Pantalla 1: elegir archivos y hojas, leer en segundo plano y mostrar errores (casos 124 y 125).
3. Pantalla 2, en dos partes: primero lo que necesita del motor, con sus pruebas, y después la pantalla (casos 128, 129 y 131 a 133).
4. Comparación en curso y pantalla 3 (casos 117 a 123, 127 y 130).
5. Guardar Excel, guardar y abrir configuración (casos 126 y 134 a 136).
6. Revisión a 1024 x 700 y con teclado, y README.

### 13.7 Fuera de alcance (etapa 7)

- Instalador `.exe`, queries desde la interfaz, tema oscuro y otros idiomas.
- Historial de comparaciones y archivos recientes.
- Porcentaje de avance: el motor no lo puede informar, y no se inventa.

## 14. Etapa 8 — Montos con valores que no lo son

### 14.1 Problema

Un reporte puede traer `N/A`, `-` o un texto en una columna de montos. La propuesta usa Monto si al menos el 95 % de los valores lo son (sección 11). Con menos, usa Texto **sin decirlo**: basta un valor malo si hay menos de 20 registros. Entonces:

- No hay tolerancia: `858.4` y `858.40` salen como diferencia.
- La columna no se suma, y el resumen no muestra que falta esa suma.
- Si los dos lados traen el mismo texto, por ejemplo `N/A`, coinciden y puede dar `CUADRA`. Como Monto sería "Monto inválido".

Con el 95 % o más se usa Monto, y esos valores darán "Monto inválido". Hoy solo se sabe al comparar.

### 14.2 Cuándo se avisa

En las parejas de columnas que se comparan, nunca en la clave:

| Situación | Tipo propuesto | Aviso |
|---|---|---|
| Al menos la mitad de los valores de cada lado son montos, pero en algún lado son menos del 95 % | Texto, como hoy | Pregunta |
| Al menos el 95 % en los dos lados, con algún valor que no lo es | Monto, como hoy | Solo informa |
| En algún lado, menos de la mitad son montos | Texto, como hoy | Ninguno: no parece una columna de montos |

- En los dos primeros casos, algún lado debe tener decimales. Una columna solo de enteros puede ser un código.
- Los montos con separador de miles, como `1,234.50`, cuentan como montos. El separador se detecta con la misma regla del 95 %, así que en estas columnas puede faltar: al usar Monto se agrega en ese lado, y `init` lo dice en el comentario.
- Una celda vacía no cuenta como valor malo. Un número con ceros iniciales no es un monto: es un código.
- El tipo propuesto no cambia. Texto es lo más estricto, y solo una persona sabe si la columna es de montos.

### 14.3 En la ventana

Es un aviso más de "Por revisar" y no bloquea la comparación:

- **Pregunta:** "MONTO parece una columna de montos, pero tiene 1 valor que no lo es: 'abc' en la fila 4 de la izquierda. Se compara como Texto, sin tolerancia ni suma." Botones: `Usar Monto` y `Dejar Texto`. Al responder queda lo decidido, con `Cambiar`.
- **Solo informa:** "MONTO tiene 1 valor que no es un monto: 'abc' en la fila 4 de la izquierda. No va a cuadrar." Botón: `Entendido`.
- Si hay varios, dice cuántos son y muestra los 5 primeros. Si las columnas se llaman distinto, muestra los dos nombres: `MONTO con IMPORTE`.
- `Usar Monto` cambia el tipo en la tabla, con la tolerancia por defecto, y la columna se suma. Es lo mismo que elegir Monto a mano, y hacerlo a mano también responde el aviso.
- Sin respuesta se compara como Texto, y el resultado lo dice: "MONTO se comparó como Texto, sin tolerancia ni suma, sin confirmar". Si se guarda la configuración, queda como comentario.
- Con una configuración abierta no se avisa: ya se revisó.

### 14.4 En `init`

El borrador agrega un comentario junto a la columna, con el lado y los números de fila. Nunca escribe los valores, como hoy. Las opciones del borrador no cambian.

```yaml
  # Parece de montos, pero 1 valor no lo es. Izquierda: fila 4. Si es un monto, usa type: amount.
  - left: "MONTO"
    right: "MONTO"
    type: text
```

### 14.5 Reglas

- Ninguna regla de comparación cambia: una configuración existente da el mismo resultado.
- La herramienta no corrige ni ignora esos valores. Como Monto, salen en "Valores inválidos" y el resultado es `NO CUADRA`.

### 14.6 Casos que deben probarse (JUnit)

| # | Caso | Esperado |
|---|---|---|
| 137 | 8 montos con decimales, uno es `abc` | Texto, con la pregunta: cantidad, valor, fila y lado |
| 138 | Responder `Usar Monto` | Tolerancia y suma; `abc` sale como "Monto inválido" |
| 139 | Responder `Dejar Texto`, y después `Cambiar` | Sigue en Texto; vuelve a preguntar |
| 140 | Comparar sin responder y guardar la configuración | El resultado y el `.yml` dicen que se comparó como Texto, sin confirmar |
| 141 | 30 montos, uno es `abc` | Monto, solo informa |
| 142 | El mismo `N/A` en los dos lados | Como Texto coincide; como Monto, dos "Monto inválido" y `NO CUADRA` |
| 143 | Columna de texto, de códigos enteros, o montos con celdas vacías | Ningún aviso |
| 144 | Exactamente la mitad son montos, y uno menos | Pregunta; no pregunta |
| 145 | Cambiar el tipo a Monto en la tabla sin usar el aviso | El aviso queda respondido |
| 146 | `init` con un valor malo | Comentario con lado y fila, sin el valor; mismas opciones que hoy |
| 147 | Valores malos en varias hojas | La fila se muestra como `Enero!4` |
| 148 | Montos como `1,234.50` y un valor malo | Solo cuenta el malo, y se avisa que falta el separador de miles |

Además, todas las pruebas anteriores siguen pasando.

### 14.7 Orden de trabajo

1. Detectar los valores en `draft` y el comentario de `init` (casos 137, 141, 143, 144, 146 y 147).
2. Avisos de la ventana, resultado y configuración guardada (casos 138 a 140, 142 y 145), y README.

### 14.8 Fuera de alcance (etapa 8)

- Leer montos escritos como `S/ 10.50` o `10,50`. Si casi todos vienen así, menos de la mitad son montos y no se avisa. Sería otra opción de formato, como `thousandsSeparator`.
- Tratar `N/A` o `-` como vacío: cambiaría las reglas de comparación.
- El mismo aviso para fechas.
