# Interfaz de escritorio del Comparador

Este documento y las imágenes de `docs/ui/pantallas/` definen la interfaz. Las reglas de comparación y los casos de prueba siguen en `docs/SPEC.md` (sección 13): la interfaz **no las cambia ni las repite**, solo usa el motor que ya existe.

## 1. Para quién y para qué

Un analista de QA que compara reportes y no programa. Tiene que saber rápido si los archivos cuadran y, si no, qué está mal y dónde.

## 2. Tecnología

- JavaFX 21 (LTS, compatible con Java 17). Solo los módulos que hagan falta, como `javafx-controls`.
- Punto de entrada nuevo, en `com.comparador.ui`. La línea de comandos (`Main`, `init`) sigue funcionando **igual**, con los mismos mensajes y códigos de salida.
- La lógica de cada pantalla va en clases sin JavaFX, para probarla con JUnit sin abrir ventanas.
- Leer, proponer, comparar y guardar se hacen fuera del hilo de la interfaz (`Task`). La ventana nunca se congela.
- Fuera de alcance: instalador `.exe`, consultas a bases de datos desde la interfaz, tema oscuro y varios idiomas.

## 3. Reglas que valen para todas las pantallas

- Ventana inicial de 1280 x 800; mínima de 1024 x 700. Las tablas crecen; los botones no.
- Tres pestañas: `1. Elegir archivos`, `2. Revisar la propuesta`, `3. Resultado`. La que todavía no se puede usar está deshabilitada. Volver atrás no borra nada.
- Si se cambia un archivo o la propuesta después de comparar, el resultado anterior deja de valer: la pestaña 3 se deshabilita hasta comparar otra vez. Nunca se muestra un resultado que no corresponde a lo que está en pantalla.
- Barra inferior fija: acciones secundarias y mensaje de estado a la izquierda; avanzar y retroceder a la derecha.
- Ningún significado depende solo del color: siempre hay texto, ícono o `≠`.
- Todo se puede usar con teclado: Tab, flechas en las tablas y Enter en el botón principal.
- Los `ComparatorException` ya traen un mensaje en español para el usuario: se muestran tal cual. Un error inesperado muestra un mensaje simple, nunca la traza.
- Ningún dato sale de la computadora: sin red, sin telemetría y sin guardar copias ni historial. No se escriben valores de los archivos en logs.

## 4. Estilo

Aspecto de programa de Windows. Sin tarjetas, bordes redondeados, sombras, degradados ni animaciones. El tema por defecto de JavaFX (Modena) trae esquinas redondeadas y degradados: hay que quitarlos en un único archivo CSS.

| Uso | Valor |
|---|---|
| Fuente | Segoe UI, 13 px |
| Fondo de ventana / tablas y campos | `#f0f0f0` / `#ffffff` |
| Texto / texto secundario | `#111111` / `#444444` |
| Bordes de paneles / de celdas | `#a0a0a0` / `#dcdcdc` |
| Cabecera de tabla / botón | `#e9e9e9` / `#e4e4e4`, borde `#8a8a8a` |
| Botón principal | igual al botón, con borde de 2 px `#0067b8` |
| Fila elegida | `#cde4f7`, texto `#111111` |
| Celda distinta | `#ffef9e`, en negrita |
| Error / correcto / aviso | `#b3261e` / `#0b6a0b` / `#f2b600` |

Alturas: botones 28 px, filas de tabla 25 px, celdas editables 28 px. Radio de esquinas: 0.

## 5. Pantallas

### 5.1 Elegir archivos (`01-inicio.png`, `02-archivos-elegidos.png`, `03-error.png`)

- Dos lados iguales: ruta de solo lectura, botón `Buscar…` y un panel donde se puede soltar un archivo.
- Al elegir un archivo se lee en segundo plano y se muestra: nombre, cantidad de registros y fila donde empieza la tabla.
- Excel con varias hojas: casillas para elegir una o más. Hoy `init` se detiene con un error en ese caso; la interfaz tiene que preguntar.
- Error que impide abrir el archivo (dañado, con contraseña, `.xls`, vacío): aparece en el panel de ese lado, con `Volver a cargar`. El otro lado no se pierde.
- `Siguiente` se habilita con los dos archivos leídos. Si no, el mensaje de estado dice qué falta.
- `Abrir configuración…` carga un `.yml` con sus archivos y opciones. Si uno de los archivos ya no está, lo dice y deja elegirlo. Si la configuración usa una query, explica que se ejecuta por línea de comandos. Con una configuración abierta aparece `Quitar configuración`.
- Texto fijo: "Tus archivos no salen de esta computadora."

### 5.2 Revisar la propuesta (`04-revisar.png`)

La propuesta sale de `com.comparador.draft` (la misma de `init`), sin escribir un archivo.

- **Por revisar:** arriba, con la cantidad. Cada punto tiene sus botones. Al responder queda una línea con lo decidido y `Cambiar`. No bloquean la comparación.

| Aviso | Botones | Efecto |
|---|---|---|
| "X e Y no se están comparando. ¿Son la misma columna?" | `Sí, compararlas` / `No` | Agrega la fila a "Qué se compara" y propone sus valores equivalentes. No se compara hasta aceptar |
| "La fila N no parece un registro. Se ignorarán 3 filas que empiezan con 'Elaborado por QA'. ¿Las ignoramos?" | `Sí, ignorarlas` / `No, incluirlas` (en singular si es una) | Se ignoran por ese texto, o se leen como registros. Sin respuesta, se incluyen. Si un registro empieza igual, no se ofrece ignorarlas y se explica |
| "MONTO parece una columna de montos, pero tiene 1 valor que no lo es: 'abc' en la fila 4 de la izquierda…" | `Usar Monto` / `Dejar Texto` | Elige cómo se compara. Sin respuesta se usa Texto, y el resultado lo dice |
| "MONTO tiene 1 valor que no es un monto: 'abc' en la fila 4 de la izquierda. No va a cuadrar." | `Entendido` | Solo informa |
| "Las fechas de la izquierda se pueden leer de dos formas." | `Día/mes` / `Mes/día` | Elige cómo se leen. Sin respuesta se usa día/mes, y el resultado lo dice |
| "CLIENTE no se va a comparar." | `Entendido` | Solo informa |
| "N registros perdieron los ceros iniciales. No van a cuadrar." | `Ver cuáles` / `Entendido` | Solo informa |
| Clave no confiable o con repetidos | `Entendido` | Solo informa. Sin clave no se puede comparar |

- **Qué identifica cada registro:** tabla con listas desplegables en la celda, `Tipo` (Texto o Fecha), `Quitar` y `Agregar fila`.
- **Qué se compara:** columna izquierda, columna derecha, tipo (Monto, Texto, Fecha), tolerancia (solo en Monto) y `Quitar`. `Agregar fila` añade una vacía.
- **Valores equivalentes:** pares como PAGADO = PAG. Cada par indica la columna a la que pertenece y solo vale en ella: el mismo valor en otra columna podría ser un error, y aceptarlo daría un `CUADRA` falso.
- **Subtotales y totales:** `init` ya los ignora. Se informa cuántas filas son.
- **Error al comparar** (por ejemplo, una fila con otra cantidad de valores): se muestra arriba, sin perder lo hecho.
- `Comparar` valida antes: sin filas a medias, sin columnas repetidas y con tolerancia numérica. El mensaje dice qué fila corregir.

### 5.3 Comparación en curso (`05-comparando.png`)

- Etapas: leer izquierda, leer derecha, comparar.
- El porcentaje solo se muestra si es real. Si el motor no lo puede informar, la barra es indeterminada: **no se inventa un avance**.
- `Cancelar` vuelve a la pestaña 2 sin perder nada y descarta el resultado, aunque la lectura termine después.

### 5.4 Resultado (`06-no-cuadra.png`, `07-cuadra.png`)

- **Veredicto:** `CUADRA` o `NO CUADRA`, según `ComparisonResult.matches()`. La interfaz nunca lo calcula por su cuenta.
- **Resumen:** registros y suma de cada columna de `totals`, en los dos lados, con `= Igual` o `≠ Distinta`. También las filas ignoradas, si las hay.
- Si quedaron fechas ambiguas sin responder: "Las fechas de la izquierda se leyeron como día/mes, sin confirmar".
- Si quedó una columna de montos sin responder: "MONTO se comparó como Texto, sin tolerancia ni suma, sin confirmar".
- **Lista de problemas:** filtra la tabla. Todos los problemas, Solo en izquierda, Solo en derecha, Ceros iniciales perdidos y Diferencias.
- El boceto no muestra otros problemas que el motor sí detecta: **Claves duplicadas, Claves vacías y Valores inválidos**. Se agregan a la lista solo cuando hay alguno. Si no, saldría `NO CUADRA` sin explicación.
- Si solo difieren las sumas (`onlyTotalsDiffer`), la tabla queda vacía con la nota que ya usa el resumen de consola.
- **Tabla:** una fila por problema, no por registro. Un registro con el cero perdido y el monto distinto ocupa dos filas. Columnas: tipo, clave, fila, columna, valor izquierdo y valor derecho.
- **Fila:** la del archivo izquierdo, o la del derecho si solo está ahí. Se muestra también en diferencias y ceros perdidos, aunque la imagen tenga una raya. Una clave duplicada muestra todas sus filas. Con varias hojas se muestra como `Enero!24` (`DataTable.rowLabel`).
- **Registro elegido:** los dos registros por columna, con las celdas distintas en amarillo y su explicación.
- **Buscar DNI o RUC:** filtra mientras se escribe, dentro del grupo elegido. Encuentra el valor de cualquiera de los dos lados.
- `Guardar Excel`: abre el diálogo para elegir dónde. Avisa, como la consola, que el archivo tiene datos de todos los registros y no solo de los problemas.
- `Guardar configuración`: guarda un `.yml` que la línea de comandos puede leer y que da el mismo resultado.
- `Nueva comparación`: vuelve a la pestaña 1 vacía.
- Guardar nunca reemplaza un archivo. Si ya existe, el mensaje lo explica y pide otro nombre, aunque Windows haya preguntado antes.
- La interfaz no genera reportes por su cuenta: solo cuando el usuario guarda.

## 6. Prueba de aceptación con los ejemplos del repositorio

Izquierda `examples/collections-report.csv`, derecha `examples/collections.csv`. Debe dar lo mismo que `examples/example-collections.yml` por consola:

- Izquierda: 7 registros, la tabla empieza en la fila 4. Derecha: 7 registros, fila 1.
- `NO CUADRA`. Sumas 4651.30 y 4291.30. 6 problemas: 1 solo en izquierda, 1 solo en derecha, 3 ceros iniciales perdidos y 1 diferencia.
- Solo en izquierda: 33218840, 2026-02-20, fila 11. Solo en derecha: 52011873, 2026-02-22, fila 8.
- Diferencia: 06051236, 2026-02-05, 150.00 contra 105.00.
- Buscar `6051236` muestra 3 filas.

El boceto usa además datos que esos archivos no tienen: la columna ESTADO/EST, el Excel con dos hojas, la fila 100 y la fila 55. Sirven para ver el diseño; hay que probarlos con archivos inventados. Donde el boceto dice `[monto]` o `[estado]`, va el valor real.

## 7. Casos que deben probarse (JUnit, sin abrir ventanas)

1. La prueba de aceptación de la sección 6.
2. Dos archivos iguales: `CUADRA` y 0 problemas.
3. Un registro con cero perdido y monto distinto: dos filas en la tabla.
4. Clave duplicada, clave vacía y monto inválido: cada uno aparece en su grupo.
5. Solo difieren las sumas: `NO CUADRA`, tabla vacía y nota.
6. Filtro y búsqueda combinados.
7. Cambiar la propuesta después de comparar: el resultado deja de estar disponible.
8. Error en un lado: el otro se conserva.
9. Excel con dos hojas: se elige una, las dos o ninguna (no deja continuar).
10. Configuración guardada desde la interfaz: la línea de comandos la lee y da el mismo resultado.
11. Cancelar: el resultado que llega tarde se descarta.
12. Todas las pruebas anteriores del proyecto siguen pasando.

## 8. Orden de trabajo

1. Dependencia, ventana con las tres pestañas, CSS y punto de entrada.
2. Pantalla 1, con lectura en segundo plano y errores.
3. Pantalla 2, con la propuesta del motor.
4. Comparación en curso y pantalla 3.
5. Guardar Excel, guardar y abrir configuración.
6. Revisión a 1024 x 700 y con teclado, y README.
