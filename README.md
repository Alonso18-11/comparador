# Comparador de datos para QA

Herramienta de línea de comandos que compara dos archivos CSV e indica si **CUADRA** o **NO CUADRA**, con el detalle de las diferencias.

Automatiza una tarea común de QA: confirmar que un archivo nuevo coincide con el original, o que un archivo no cambió después de un pase a producción.

> **Estado:** etapa 1 completa (CSV contra CSV).
> El comportamiento detallado está en [docs/SPEC.md](docs/SPEC.md).

## Qué detecta

- Registros que están en un solo archivo.
- Valores distintos, de texto o de monto. Los montos usan una tolerancia configurable.
- Claves duplicadas o vacías, y montos inválidos.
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

## Ejemplo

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

## Configuración

```yaml
name: "Nuevo contra original"
left:
  path: "data/nuevo.csv"
  delimiter: ","          # opcional, por defecto coma
  encoding: "UTF-8"       # opcional, por defecto UTF-8
  header: true            # opcional; con false, las columnas se llaman "1", "2", "3"...
right:
  path: "data/original.csv"
key:                      # columnas que identifican el registro
  left: ["DNI"]
  right: ["DNI"]
compare:                  # opcional: columnas a comparar
  - left: "MONTO"
    right: "MONTO"
    type: amount          # amount | text
    tolerance: 0.01       # opcional, solo para amount
totals:                   # opcional: columna de monto que se suma en cada archivo
  left: "MONTO"
  right: "MONTO"
report:
  path: "reports/"
```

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
| `2` | Error: la comparación no se pudo completar, o ningún archivo tiene registros |

## Datos

Todos los datos de ejemplo y de pruebas son inventados. Las carpetas `data/` y `reports/` y los archivos `*.local.yml` no se suben a Git.
