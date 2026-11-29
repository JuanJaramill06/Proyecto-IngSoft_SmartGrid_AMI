package com.icesi.smartgrid.simulador;

import com.icesi.smartgrid.nucleo.dominio.Datagrama;
import com.icesi.smartgrid.nucleo.dominio.TipoDispositivo;

import java.nio.file.Path;
import java.time.Instant;
import java.util.EnumMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Punto de entrada del simulador (docs/specs/05-simulador.md). Junta las piezas de los
 * commits anteriores: lee los parametros de la linea de comandos (RF-19c), construye los
 * dispositivos o el lector del dataset (RF-17), envia por HTTP con reintentos (RF-18/RF-19d)
 * y reporta la tasa real alcanzada al terminar (AC-05-1).
 */
public final class SimuladorAmi {

    private SimuladorAmi() {
    }

    public static void main(String[] args) {
        ParametrosSimulacion parametros = ParametrosSimulacion.deArgumentos(args);
        RedInestable redInestable = new RedInestable(parametros.pctRedInestable(), parametros.semilla(), 200);
        // Claves de dispositivo (spec 08): las mismas variables que usa el monolito/distribuido,
        // una por tipo (un mismo simulador puede mezclar medidores, macros y terminales).
        Map<TipoDispositivo, String> clavesPorTipo = new EnumMap<>(TipoDispositivo.class);
        // Solo las definidas: un null en el mapa hacia fallar Map.copyOf al arrancar.
        Map.of(TipoDispositivo.SMART_METER, "SMARTGRID_CLAVE_MEDIDORES",
                TipoDispositivo.MACROMEDIDOR, "SMARTGRID_CLAVE_MACROS",
                TipoDispositivo.TERMINAL_CAMPO, "SMARTGRID_CLAVE_TERMINALES").forEach((tipo, variable) -> {
                    String clave = System.getenv(variable);
                    if (clave != null && !clave.isBlank()) {
                        clavesPorTipo.put(tipo, clave);
                    }
                });
        String claveCuadrillas = System.getenv("SMARTGRID_CLAVE_CUADRILLAS");
        Path rutaMetricas = Path.of("metricas", "envios-" + parametros.idCorrida() + ".csv");
        OpcionesDataset opciones = OpcionesDataset.deArgumentos(args);
        ReporteCorrida reporte;
        if (EmisorIce.esIce(parametros.destino())) {
            // Distribuido (D-26): --destino "ice:SmartGridIceGrid/Locator:tcp -h <host> -p <puerto>"
            try (EmisorIce ice = new EmisorIce(parametros.destino(), redInestable, 5, 50, clavesPorTipo,
                    claveCuadrillas)) {
                reporte = ejecutar(parametros, opciones, ice, rutaMetricas);
            }
        } else {
            ClienteEnvio cliente = new ClienteEnvio(parametros.destino(), redInestable, 5, 50, clavesPorTipo,
                    claveCuadrillas);
            reporte = ejecutar(parametros, opciones, cliente, rutaMetricas);
        }
        imprimirReporte(reporte, rutaMetricas);
    }

    /**
     * Corre una simulacion completa y devuelve el reporte; separado de {@code main} para que
     * las pruebas de integracion puedan pasar un {@link Emisor} de prueba y una ruta de
     * metricas en un directorio temporal.
     */
    public static ReporteCorrida ejecutar(ParametrosSimulacion parametros, Emisor emisor, Path rutaMetricas) {
        return ejecutar(parametros, OpcionesDataset.POR_DEFECTO, emisor, rutaMetricas);
    }

    public static ReporteCorrida ejecutar(ParametrosSimulacion parametros, OpcionesDataset opciones, Emisor emisor,
                                         Path rutaMetricas) {
        try (EscritorMetricas escritor = new EscritorMetricas(rutaMetricas)) {
            if (parametros.rutaDatasetCsv() != null) {
                return ejecutarDesdeDataset(parametros, opciones, emisor, escritor);
            }
            List<GeneradorDispositivo> dispositivos = FabricaDispositivos.crear(parametros);
            return new OrquestadorSimulacion(dispositivos, parametros, emisor, escritor).ejecutar();
        }
    }

    /**
     * RF-17 (rama dataset): el lector recorre el CSV en orden y cada fila sale en su instante
     * fijo (inicio + n/tasa); el envio lo hace el {@link Despachador}, igual que en la rama
     * sintetica, asi la lentitud del servidor no baja la tasa ofrecida.
     */
    private static ReporteCorrida ejecutarDesdeDataset(ParametrosSimulacion parametros, OpcionesDataset opciones,
                                                         Emisor emisor, EscritorMetricas escritor) {
        long intervaloNanos = ProgramadorTasa.intervaloNanos(parametros.tasaMsgPorSegundo());
        // Respeta --duracion tambien con el dataset (47 GB no se reenvian completos en una corrida).
        long maximo = Math.max(1, ProgramadorTasa.totalMensajesEsperados(parametros.tasaMsgPorSegundo(),
                parametros.duracionSegundos()));
        InyectorCriticos inyector = new InyectorCriticos(parametros.pctCriticos(), parametros.semilla() + 1000);
        Despachador despachador = new Despachador(emisor, escritor, parametros.concurrencia());
        Path ruta = Path.of(parametros.rutaDatasetCsv());
        long inicioNanos = System.nanoTime();
        try (LectorDatasetIntercalado porHora = opciones.ordenPorHora() ? new LectorDatasetIntercalado(ruta) : null;
             LectorDatasetCsv enOrden = opciones.ordenPorHora() ? null : new LectorDatasetCsv(ruta)) {
            Iterator<Datagrama> lector = porHora != null ? porHora : enOrden;
            for (long n = 0; n < maximo && lector.hasNext() && !Thread.currentThread().isInterrupted(); n++) {
                Despachador.esperarHasta(inicioNanos + n * intervaloNanos);
                Datagrama fila = lector.next();
                // Por defecto la lectura sale con la hora del envio (como un medidor en vivo) y no
                // choca con el año 2025 ya cargado en la base; --timestamp-original lo conserva.
                Datagrama lectura = opciones.timestampOriginal() ? fila : Datagrama.deContrato(fila.meterId(),
                        fila.transformerId(), Instant.now(), fila.voltageRms(), fila.activePower(),
                        fila.cumulativeKwh(), fila.eventCode());
                despachador.enviar(inyector.aplicar(lectura), false);
            }
        }
        return despachador.terminar(parametros.tasaMsgPorSegundo(), OrquestadorSimulacion.ESPERA_FINAL_SEGUNDOS,
                TimeUnit.SECONDS);
    }

    /**
     * Opciones de la rama dataset: {@code --orden hora|archivo} (por defecto hora, ver
     * {@link LectorDatasetIntercalado}) y {@code --timestamp-original}.
     */
    public record OpcionesDataset(boolean ordenPorHora, boolean timestampOriginal) {
        public static final OpcionesDataset POR_DEFECTO = new OpcionesDataset(true, false);

        static OpcionesDataset deArgumentos(String[] args) {
            List<String> lista = List.of(args);
            int i = lista.indexOf("--orden");
            boolean porHora = i < 0 || i + 1 >= lista.size() || !"archivo".equalsIgnoreCase(lista.get(i + 1));
            return new OpcionesDataset(porHora, lista.contains("--timestamp-original"));
        }
    }

    private static void imprimirReporte(ReporteCorrida reporte, Path rutaMetricas) {
        System.out.printf(
                "tasa pedida=%.2f msg/s, tasa real=%.2f msg/s (%s), enviados=%d, exitosos=%d, rechazados=%d%n",
                reporte.tasaPedidaMsgPorSegundo(), reporte.tasaRealMsgPorSegundo(),
                reporte.dentroDeTolerancia() ? "dentro de tolerancia" : "FUERA de tolerancia",
                reporte.totalEnviados(), reporte.totalExitosos(), reporte.totalRechazados());
        System.out.println("metricas en " + rutaMetricas.toAbsolutePath());
    }
}
