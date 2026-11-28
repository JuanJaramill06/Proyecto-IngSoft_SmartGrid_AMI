// =============================================================================
// Contrato ICE de la arquitectura distribuida (docs/specs/07, 13 §4-§6, D-20/D-21/D-26).
//
// Del Slice salen los "Client-Side Proxy" (stubs *Prx) y los "Server-Side Proxy"
// (esqueletos que implementa cada servant) del patron Broker (POSA 1, 13 §4); IceGrid
// hace de Broker: localiza al receptor por su identidad, sin IP ni puerto.
//
// El codigo Java se genera con scripts/ice/generar-slice.sh (slice2java 3.7) en
// src/main/java-generado; NO se edita a mano.
// =============================================================================

#pragma once

// Paquete Java: com.icesi.smartgrid.distribuido.contrato ("ice" es un prefijo reservado).
[["java:package:com.icesi.smartgrid.distribuido"]]
module contrato
{
    // -------------------------------------------------------------------------
    // Contrato R12 (docs/specs/01-contrato-datagrama.md): los mismos campos que el JSON
    // del monolito, ahora como struct. timestamp va como texto ISO-8601, igual que en el
    // JSON (sin zona = UTC), para que el Validador lo lea exactamente igual.
    // -------------------------------------------------------------------------
    struct Datagrama
    {
        string meterId;
        string transformerId;
        string timestamp;
        double voltageRms;
        double activePower;
        double cumulativeKwh;
        string eventCode;
    }

    sequence<string> Motivos;

    // Misma semantica que RF-04 en HTTP, para comparar ambas arquitecturas con las mismas
    // metricas: 202 aceptado, 400 invalido (con motivos), 401 sin credencial, 503 saturado.
    struct Respuesta
    {
        int codigo;
        bool nuevo;
        bool critico;
        Motivos motivos;
    }

    // -------------------------------------------------------------------------
    // receptor-datagramas (2 replicas en un replica-group de IceGrid, round-robin).
    // Identidad bien conocida: "receptor-datagramas" (se localiza via IceGrid).
    // claveDispositivo: credencial por tipo de dispositivo (spec 08); la verifica el
    // ProxyProteccionIngesta antes de delegar en el servicio real (13 §1).
    // -------------------------------------------------------------------------
    // ["amd"] (despacho asincrono): el hilo de ICE entrega la peticion al pool acotado del
    // receptor (Thread Pool, 13 §7) y queda libre; la respuesta sale cuando el pool termina.
    // Asi el rechazo por cola llena (503) es inmediato y los hilos no crecen con la rafaga.
    interface ServicioIngesta
    {
        // CUC "Transmitir telemetria" y "Registrar evento" (medidores, macros, terminales).
        ["amd"] Respuesta enviarDatagrama(string claveDispositivo, Datagrama datagrama);

        // CUC "Registrar evento" desde una terminal de campo o una cuadrilla (sin medicion).
        ["amd"] Respuesta enviarEvento(string claveDispositivo, Datagrama evento, string origen, string descripcion);
    }

    // -------------------------------------------------------------------------
    // Lo que el receptor ya valido y enriquecio (RF-01b) y entrega al consumidor.
    // -------------------------------------------------------------------------
    struct LecturaValidada
    {
        Datagrama datagrama;
        string circuitoId;
        string zona;
        string origen;        // TELEMETRIA, TERMINAL o CUADRILLA
        string descripcion;   // solo reportes de campo; "" si no hay
    }

    // Asynchronous Queuing (13 §5): el receptor PUBLICA en el topico IceStorm
    // "topic.lecturas" (oneway, sin esperar); cada consumidor-datagramas es suscriptor.
    // El mismo tipo sirve para el topico de dead-letter "topic.lecturas.dlq".
    interface ConsumidorLecturas
    {
        void lectura(LecturaValidada lectura);
    }

    // Reliable Messaging (13 §6): los criticos van TWOWAY al consumidor (localizado por
    // IceGrid). Si la llamada vuelve sin excepcion, el consumidor ya lo registro en
    // inbox_critico (o ya lo tenia: es idempotente) y el receptor purga su outbox.
    interface ConsumidorCriticos
    {
        void enviarCritico(LecturaValidada lectura);
    }
}
