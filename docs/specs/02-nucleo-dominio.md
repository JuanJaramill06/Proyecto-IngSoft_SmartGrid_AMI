# 02 – Librería compartida `nucleo`

Módulo Maven `src/nucleo` usado por monolito y distribuido (misma lógica, distinta arquitectura: esto aísla el efecto de la arquitectura en las métricas).

## Paquetes
- `dominio`: `Datagrama`, `Evento`, `Alarma`, `Medidor`, `Transformador`, `ResultadoBalance`, `Validador`.
- `persistencia`: `RepositorioLecturas`, `RepositorioAlarmas`, `RepositorioUsuarios`, `RepositorioEventos` (JDBC, sin ORM pesado; inserción por lotes).
- `analitica`: `CalculadorBalance` (puro, sin I/O de red).

## Requisitos
- RF-05 `Validador.validar(Datagrama)` devuelve lista de errores (vacía = válido).
- RF-06 Inserción por lotes de hasta 500 filas con `ON CONFLICT DO NOTHING`.
- RF-07 `CalculadorBalance` calcula energía mensual = max − min de `cumulative_kwh` por medidor y mes.
- RNF-08 Sin dependencia de Spring en `dominio` y `analitica`.

## AC
- AC-02-1 Pruebas unitarias ≥ 80 % de líneas en `dominio` y `analitica`.
- AC-02-2 Con el caso T-101/enero el balance da pérdida 3,49 % (±0,05).
