# 12 – Informe, entregables y sustentación (según la consigna)

## Estructura del paquete
`docs/Informe Arquitectura SmartGrid AMI.pdf`, `docs/diagramas/` (alta resolución), `model/SmartGrid AMI Architecture.vpp`, `src/monolito-base/`, `src/arquitectura-distribuida/`, `src/simulador-ami/` (más `src/nucleo/` como dependencia común, D-15), `README.md` raíz, `docs/iag/`.

## Informe (6 secciones obligatorias)
1. **Retroalimentación aplicada**: lista breve de las correcciones hechas solo al CUC y al Deployment del Parcial 2 (antes/después).
2. **Drivers y QAW**: matriz de priorización (valor de negocio × riesgo técnico); escenarios QAW de 6 partes (Source, Stimulus, Artifact, Environment, Response, Response Measure), mínimo:
   - QAW-1 Escalabilidad/rendimiento ante ráfagas (2.500 dg/s).
   - QAW-2 Fiabilidad: entrega garantizada de Last Gasp y alarmas de fraude sobre red inestable.
   - QAW-3 Latencia de notificación a los 30 operadores del COD.
   - QAW-4 Interoperabilidad/Modificabilidad: consultas externas (contrato JSON/HTTP independiente de la plataforma) y evolución tecnológica (lista de eventos administrable, MVC).
   Análisis de trade-offs (p. ej. entrega persistente vs latencia de ingesta; desacoplamiento vs sobrecarga de serialización).
3. **Estilos y patrones**: una ficha por patrón siguiendo la estructura de las sesiones 26-28 (propósito, fuerzas, participantes canónicos con diagrama de clases y de secuencia UML 2.5, mapeo a nuestros componentes) con (a) driver/QAW atacado, (b) fuerzas en conflicto, (c) mapeo de componentes a participantes canónicos, (d) ventajas, limitaciones y trade-offs. Contenido base en 13; Fork/Join y Broker se documentan como evaluados y descartados, con su justificación.
4. **Vistas UML 2.5**: CUC corregido y Deployment global (Flynn: borde SISD, ingesta/colas, análisis MIMD/SIMD, almacenamiento particionado para series de tiempo y relacional, `<<artifact>>`, protocolos).
5. **Diseño experimental y resultados**: protocolo, tablas y gráficas monolito vs distribuido (tiempo real y análisis anual), balance anual, conclusiones atadas a drivers.
6. **Anexo IAG Nivel 3**: declaración y registro de prompts relevantes.

## Requisitos
- RF-42 Cada patrón de 07 aparece en el código con una clase/paquete identificable (se preguntará en la sustentación "justificación e implementación en código").
- RF-43 El README raíz explica paso a paso cómo cargar el dataset, desplegar y reproducir cada experimento.
- RF-44 Ambos diseños se pueden ejecutar en vivo en la sustentación (guion en `docs/demo.md`).

## AC
- AC-12-1 Las 6 secciones existen y cada una cita su especificación fuente.
- AC-12-2 Cada integrante puede explicar sin ayuda: correcciones, QAW, un patrón en el código, el deployment y los resultados.
- AC-12-3 Diagrama y código coinciden componente por componente (AC-10-3).
