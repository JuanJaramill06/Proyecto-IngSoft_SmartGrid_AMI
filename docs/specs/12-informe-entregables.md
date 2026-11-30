# 12 – Informe, entregables y sustentación (según la consigna)

## Estructura del paquete
`docs/Informe Arquitectura SmartGrid AMI.pdf`, `docs/diagramas/` (alta resolución), `model/SmartGrid AMI Architecture.vpp`, `src/monolito-base/`, `src/arquitectura-distribuida/`, `src/simulador-ami/` (más `src/nucleo/` como dependencia común, D-15), `README.md` raíz, `docs/iag/`.

## Informe (6 secciones obligatorias)
1. **Retroalimentación aplicada**: lista breve de las correcciones hechas solo al CUC y al Deployment del Parcial 2 (antes/después).
2. **Drivers y QAW**: matriz de priorización (valor de negocio × riesgo técnico); escenarios QAW de 6 partes (Source, Stimulus, Artifact, Environment, Response, Response Measure). Los 3 primeros son los propios del equipo (D-23), con cifras ya fijadas:
   - **QAW-1 Hora pico con corte masivo en un circuito** (Rendimiento y Concurrencia). Estímulo: 1.000 dg/s durante 1 h; en 1 min, 500 medidores de un circuito emiten `LAST_GASP`; 30 operadores consultan el mapa a la vez. Respuesta: cada operador ve el corte de su zona sin perder datagramas. Medida: 99 % de alarmas en pantalla en <5 s desde la llegada del datagrama, 0 datagramas confirmados perdidos, mapa cargado en <2 s con 30 operadores conectados.
   - **QAW-2 Crecimiento del parque de 800.000 a 2.000.000 de medidores** (Escalabilidad y Rendimiento). Estímulo: en 12 meses el pico sube de 1.000 a 2.500 dg/s, el volumen diario llega a ~62 M y el balance mensual debe cubrir todos los transformadores. Respuesta: el sistema sigue en servicio durante la incorporación. Medida: con 2.500 dg/s, 99 % de alarmas en <5 s, 0 datagramas perdidos, 0 min de indisponibilidad, balance mensual de todos los transformadores en <4 h.
   - **QAW-3 Acceso indebido al mapa de la red en tiempo real** (Seguridad y Rendimiento). Estímulo: 100 contraseñas/min contra el login; si entra, consulta circuitos de zonas no asignadas y envía estados falsos de "corte" para simular una falla; de fondo, >2.500 dg/s con 30 operadores conectados. Respuesta: cada operador ve solo sus zonas/circuitos; el mapa nunca muestra un estado que no venga de un datagrama legítimo; queda registro de cada intento. Medida: 100 % de accesos sin autenticar rechazados, bloqueo de cuenta tras 5 intentos fallidos, 0 consultas exitosas a circuitos no asignados, 0 estados falsos en el mapa, alerta al administrador en <1 min, mapa en <2 s con 30 operadores.
   - **QAW-4 Interoperabilidad/Modificabilidad** (de la consigna, no negociable): consultas externas (contrato JSON/HTTP independiente de la plataforma) y evolución tecnológica (lista de eventos administrable, MVC, reubicación del `maestro-analitica` vía Broker/IceGrid sin tocar clientes).
   Análisis de trade-offs (p. ej. entrega persistente vs latencia de ingesta; desacoplamiento vs sobrecarga de serialización; bloqueo de cuenta vs disponibilidad para el operador legítimo).
3. **Estilos y patrones**: una ficha por patrón siguiendo la estructura de las sesiones 26-28 (propósito, fuerzas, participantes canónicos con diagrama de clases y de secuencia UML 2.5, mapeo a nuestros componentes) con (a) driver/QAW atacado, (b) fuerzas en conflicto, (c) mapeo de componentes a participantes canónicos, (d) ventajas, limitaciones y trade-offs. Contenido base en 13; Fork/Join se documenta como evaluado y descartado, con su justificación. Broker **se documenta como implementado con ZeroC ICE/IceGrid** (D-20/D-21), ya no como descartado.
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
