#pragma once

[["java:package:com.icesi.smartgrid.distribuido"]]
module contrato
{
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

    struct Respuesta
    {
        int codigo;
        bool nuevo;
        bool critico;
        Motivos motivos;
    }

    interface ServicioIngesta
    {
        ["amd"] Respuesta enviarDatagrama(string claveDispositivo, Datagrama datagrama);

        ["amd"] Respuesta enviarEvento(string claveDispositivo, Datagrama evento, string origen, string descripcion);
    }

    struct LecturaValidada
    {
        Datagrama datagrama;
        string circuitoId;
        string zona;
        string origen;
        string descripcion;
    }

    interface ConsumidorLecturas
    {
        void lectura(LecturaValidada lectura);
    }

    interface ConsumidorCriticos
    {
        void enviarCritico(LecturaValidada lectura);
    }

    struct ExtremoMedidor
    {
        string transformerId;
        string meterId;
        bool esMacro;
        double minimoKwh;
        double maximoKwh;
        long lecturas;
    }

    sequence<ExtremoMedidor> ExtremosMedidor;

    struct TareaBalance
    {
        long entregaId;
        string transformerId;
        int mes;
        ExtremoMedidor macro;
        ExtremosMedidor medidores;
    }

    struct RespuestaTarea
    {
        bool hayTarea;
        bool masTrabajo;
        TareaBalance tarea;
    }

    struct ResultadoParcialBalance
    {
        long entregaId;
        string transformerId;
        int mes;
        double energiaMacroKwh;
        double energiaMedidoresKwh;
        double perdidaKwh;
        double perdidaPct;
        string clase;
    }

    sequence<int> Meses;
    sequence<string> Transformadores;

    enum EstadoEjecucionBalance { SinEjecucion, EnCurso, Completada, Fallida }

    struct EjecucionBalance
    {
        long numero;
        EstadoEjecucionBalance estado;
        string inicio;
        string fin;
        long duracionMs;
        long cpuMs;
        long memoriaPicoMb;
        int transformadoresCalculados;
        int circuitosCalculados;
        int sinDatos;
        int hallazgos;
        string error;
    }

    interface ServicioAnalitica
    {
        EjecucionBalance ejecutarAnio(int anio, Meses meses, Transformadores filtroTransformadores);
        EjecucionBalance obtenerUltimaEjecucion();

        RespuestaTarea obtenerTarea();
        void confirmarParcial(ResultadoParcialBalance resultado);
    }
}
