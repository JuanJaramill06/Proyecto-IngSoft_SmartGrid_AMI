package com.icesi.smartgrid.distribuido.maestro;

import com.icesi.smartgrid.distribuido.contrato.RespuestaTarea;
import com.icesi.smartgrid.distribuido.contrato.ServicioAnaliticaPrx;
import com.icesi.smartgrid.nucleo.dominio.ResultadoBalance;
import com.zeroc.Ice.Communicator;
import com.zeroc.Ice.InitializationData;
import com.zeroc.Ice.Util;

import java.util.concurrent.atomic.AtomicBoolean;

public final class ServidorWorker {

    private static final System.Logger LOG = System.getLogger(ServidorWorker.class.getName());

    private ServidorWorker() {
    }

    public static void main(String[] args) {
        InitializationData datos = new InitializationData();
        datos.properties = Util.createProperties(args);

        try (Communicator ice = Util.initialize(args, datos)) {
            String identidadMaestro = ice.getProperties()
                    .getPropertyWithDefault("SmartGrid.Maestro", ServicioAnaliticaIce.IDENTIDAD);
            ServicioAnaliticaPrx maestro = ServicioAnaliticaPrx.checkedCast(ice.stringToProxy(identidadMaestro));
            if (maestro == null) {
                throw new IllegalStateException("SmartGrid.Maestro no apunta a un ServicioAnalitica");
            }

            AtomicBoolean detener = new AtomicBoolean(false);
            Thread bucle = new Thread(() -> ejecutarBucle(maestro, detener), "worker-balance");
            bucle.setDaemon(true);
            bucle.start();

            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                detener.set(true);
                ice.shutdown();
            }));
            ice.waitForShutdown();
        }
    }

    public static void ejecutarBucle(ServicioAnaliticaPrx maestro, AtomicBoolean detener) {
        WorkerBalance worker = new WorkerBalance();
        while (!detener.get()) {
            RespuestaTarea respuesta;
            try {
                respuesta = maestro.obtenerTarea();
            } catch (com.zeroc.Ice.LocalException e) {
                LOG.log(System.Logger.Level.WARNING, "no se pudo contactar al maestro-analitica: {0}", e.getMessage());
                dormir(1000);
                continue;
            }
            if (respuesta.hayTarea) {
                Tarea tarea = ConversionAnalitica.deIce(respuesta.tarea);
                ResultadoBalance resultado = worker.procesarTarea(tarea);
                maestro.confirmarParcial(ConversionAnalitica.aIce(respuesta.tarea.entregaId, resultado));
            } else {
                dormir(respuesta.masTrabajo ? 50 : 1000);
            }
        }
    }

    private static void dormir(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
