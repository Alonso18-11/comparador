# Comparador de datos para QA

Herramienta de línea de comandos que compara dos archivos CSV e indica si **CUADRA** o **NO CUADRA**, con el detalle de las diferencias.

Automatiza una tarea común de QA: confirmar que un archivo nuevo coincide con el original, o que un archivo no cambió después de un pase a producción.

> **Estado:** en construcción. La lógica de comparación (claves, textos, montos con tolerancia y totales) y la lectura de la configuración YAML ya funcionan y tienen pruebas; todavía no se puede ejecutar desde la línea de comandos.
> El comportamiento previsto está en [docs/SPEC.md](docs/SPEC.md).

## Requisitos

- Java 17 o superior
- Maven 3.9 o superior

## Compilar y probar

```
mvn test
```

## Ejecutar

Todavía no disponible. El uso previsto es:

```
java -jar comparador.jar examples/example.yml
```

## Datos

Todos los datos de ejemplo y de pruebas son inventados. Las carpetas `data/` y `reports/` y los archivos `*.local.yml` no se suben a Git.
