package com.icesi.smartgrid.simulador;

import com.icesi.smartgrid.nucleo.dominio.Datagrama;

import java.nio.file.Path;
import java.util.List;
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
        ClienteEnvio cliente = new ClienteEnvio(parametros.destino(), redInestable, 5, 50);
        Path rutaMetricas = Path.of("metricas", "envios-" + parametros.idCorrida() + ".csv");

        ReporteCorrida reporte = ejecutar(parametros, cliente, rutaMetricas);
        imprimirReporte(reporte, rutaMetricas);
    }

    /**
     * Corre una simulacion completa y devuelve el reporte; separado de {@code main} para que
     * las pruebas de integracion puedan pasar un {@link Emisor} de prueba y una ruta de
     * metricas en un directorio temporal.
     */
    public static ReporteCorrida ejecutar(ParametrosSimulacion parametros, Emisor emisor, Path rutaMetricas) {
        try (EscritorMetricas escritor = new EscritorMetricas(rutaMetricas)) {
            if (parametros.rutaDatasetCsv() != null) {
                return ejecutarDesdeDataset(parametros, emisor, escritor);
            }
            List<GeneradorDispositivo> dispositivos = FabricaDispositivos.crear(parametros);
            return new OrquestadorSimulacion(dispositivos, parametros, emisor, escritor).ejecutar();
        }
    }

    /** RF-17 (rama dataset): secuencial, un solo hilo, respetando la tasa pedida. */
    private static ReporteCorrida ejecutarDesdeDataset(ParametrosSimulacion parametros, Emisor emisor,
                                                         EscritorMetricas escritor) {
        long intervaloNanos = ProgramadorTasa.intervaloNanos(parametros.tasaMsgPorSegundo());
        long enviados = 0;
        long exitosos = 0;
        long inicioNanos = System.nanoTime();

        try (LectorDatasetCsv lector = new LectorDatasetCsv(Path.of(parametros.rutaDatasetCsv()))) {
            while (lector.hasNext()) {
                Datagrama lectura = lector.next();
                ResultadoEnvio resultado = emisor.enviarDatagrama(lectura);
                escritor.registrar(resultado);
                enviados++;
                if (resultado.exito()) {
                    exitosos++;
                }
                dormir(intervaloNanos);
            }
        }

        double tasaReal = ProgramadorTasa.tasaReal(enviados, System.nanoTime() - inicioNanos);
        return new ReporteCorrida(parametros.tasaMsgPorSegundo(), tasaReal,
                ProgramadorTasa.dentroDeTolerancia(parametros.tasaMsgPorSegundo(), tasaReal),
                enviados, exitosos, enviados - exitosos);
    }

    private static void dormir(long nanos) {
        try {
            TimeUnit.NANOSECONDS.sleep(nanos);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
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
