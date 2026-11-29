package com.icesi.smartgrid.simulador;

import com.icesi.smartgrid.nucleo.dominio.Datagrama;
import com.icesi.smartgrid.nucleo.dominio.TipoDispositivo;

import java.nio.file.Path;
import java.util.EnumMap;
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
        clavesPorTipo.put(TipoDispositivo.SMART_METER, System.getenv("SMARTGRID_CLAVE_MEDIDORES"));
        clavesPorTipo.put(TipoDispositivo.MACROMEDIDOR, System.getenv("SMARTGRID_CLAVE_MACROS"));
        clavesPorTipo.put(TipoDispositivo.TERMINAL_CAMPO, System.getenv("SMARTGRID_CLAVE_TERMINALES"));
        String claveCuadrillas = System.getenv("SMARTGRID_CLAVE_CUADRILLAS");
        ClienteEnvio cliente = new ClienteEnvio(parametros.destino(), redInestable, 5, 50, clavesPorTipo, claveCuadrillas);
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

    /**
     * RF-17 (rama dataset): el lector recorre el CSV en orden y cada fila sale en su instante
     * fijo (inicio + n/tasa); el envio lo hace el {@link Despachador}, igual que en la rama
     * sintetica, asi la lentitud del servidor no baja la tasa ofrecida.
     */
    private static ReporteCorrida ejecutarDesdeDataset(ParametrosSimulacion parametros, Emisor emisor,
                                                         EscritorMetricas escritor) {
        long intervaloNanos = ProgramadorTasa.intervaloNanos(parametros.tasaMsgPorSegundo());
        Despachador despachador = new Despachador(emisor, escritor, parametros.concurrencia());
        long inicioNanos = System.nanoTime();

        try (LectorDatasetCsv lector = new LectorDatasetCsv(Path.of(parametros.rutaDatasetCsv()))) {
            for (long n = 0; lector.hasNext() && !Thread.currentThread().isInterrupted(); n++) {
                Despachador.esperarHasta(inicioNanos + n * intervaloNanos);
                Datagrama lectura = lector.next();
                despachador.enviar(lectura, false);
            }
        }
        return despachador.terminar(parametros.tasaMsgPorSegundo(), OrquestadorSimulacion.ESPERA_FINAL_SEGUNDOS,
                TimeUnit.SECONDS);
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
