package com.icesi.smartgrid.distribuido.ingesta;

import com.icesi.smartgrid.distribuido.comun.FuenteDatos;
import com.icesi.smartgrid.distribuido.contrato.ConsumidorCriticosPrx;
import com.icesi.smartgrid.nucleo.dominio.ClavesDispositivo;
import com.icesi.smartgrid.nucleo.persistencia.EjecutorSql;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioCatalogo;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioTopologia;
import com.zeroc.Ice.Communicator;
import com.zeroc.Ice.InitializationData;
import com.zeroc.Ice.ObjectAdapter;
import com.zeroc.Ice.Properties;
import com.zeroc.Ice.Util;
import com.zeroc.IceStorm.TopicManagerPrx;

import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public final class ServidorReceptor {

    private static final System.Logger LOG = System.getLogger(ServidorReceptor.class.getName());

    static final long RECARGA_SEGUNDOS = 30;

    private ServidorReceptor() {
    }

    public static void main(String[] args) {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        InitializationData datos = new InitializationData();
        datos.properties = Util.createProperties(args);
        datos.properties.setProperty("Ice.ThreadPool.Server.Size",
                datos.properties.getPropertyWithDefault("Ice.ThreadPool.Server.Size", "2"));
        datos.properties.setProperty("Ice.ThreadPool.Server.SizeMax",
                datos.properties.getPropertyWithDefault("Ice.ThreadPool.Server.SizeMax", "2"));

        try (Communicator ice = Util.initialize(args, datos)) {
            Runtime.getRuntime().addShutdownHook(new Thread(ice::shutdown));
            arrancar(ice, System.getenv());
            ice.waitForShutdown();
        }
    }

    public static PoolValidacion arrancar(Communicator ice, Map<String, String> entorno) {
        Properties propiedades = ice.getProperties();
        EjecutorSql sql = new EjecutorSql(FuenteDatos.conPoolDelEntorno(entorno, "receptor"));
        CargadorRed red = new CargadorRed(new RepositorioTopologia(sql), new RepositorioCatalogo(sql));
        cargarConReintentos(red);
        ScheduledExecutorService recarga = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread hilo = new Thread(r, "recarga-red");
            hilo.setDaemon(true);
            return hilo;
        });
        recarga.scheduleWithFixedDelay(() -> {
            try {
                red.recargar();
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.WARNING, "no se pudo recargar la red: {0}", e.getMessage());
            }
        }, RECARGA_SEGUNDOS, RECARGA_SEGUNDOS, TimeUnit.SECONDS);

        TopicManagerPrx topicos = TopicManagerPrx.checkedCast(ice.propertyToProxy("SmartGrid.TopicManager"));
        if (topicos == null) {
            throw new IllegalStateException("SmartGrid.TopicManager no apunta a un TopicManager de IceStorm");
        }
        ConsumidorCriticosPrx consumidor = ConsumidorCriticosPrx.uncheckedCast(
                ice.stringToProxy(propiedades.getPropertyWithDefault("SmartGrid.ConsumidorCriticos", "consumidor-criticos")))
                .ice_invocationTimeout(propiedades.getPropertyAsIntWithDefault("SmartGrid.Criticos.TimeoutMs", 2000));
        EmisorConfiable emisor = new EmisorConfiable(new RepositorioOutbox(sql), EmisorConfiable.Destino.porIce(consumidor))
                .reintentarCada(propiedades.getPropertyAsIntWithDefault("SmartGrid.Criticos.ReintentoMs", 2000),
                        TimeUnit.MILLISECONDS)
                .purgarConfirmadosCada(1, TimeUnit.HOURS, java.time.Duration.ofDays(1));
        Ingesta real = new ServicioIngestaReal(red, new EntregaReceptor(new EntregaIceStorm(topicos), emisor));
        Ingesta protegido = new ProxyProteccionIngesta(real, ClavesDispositivo.delEntorno(entorno));
        PoolValidacion pool = new PoolValidacion(protegido,
                propiedades.getPropertyAsIntWithDefault("SmartGrid.Receptor.Hilos", PoolValidacion.HILOS_POR_DEFECTO),
                propiedades.getPropertyAsIntWithDefault("SmartGrid.Receptor.Cola", PoolValidacion.COLA_POR_DEFECTO));

        ObjectAdapter adapter = ice.createObjectAdapter("ReceptorAdapter");
        adapter.add(new ReceptorIce(pool), Util.stringToIdentity(ReceptorIce.IDENTIDAD));
        adapter.activate();
        LOG.log(System.Logger.Level.INFO, "receptor-datagramas listo");
        return pool;
    }

    private static void cargarConReintentos(CargadorRed red) {
        for (int intento = 1; ; intento++) {
            try {
                red.recargar();
                return;
            } catch (RuntimeException e) {
                if (intento >= 30) {
                    throw e;
                }
                LOG.log(System.Logger.Level.WARNING, "base no disponible (intento {0}): {1}", intento, e.getMessage());
                try {
                    Thread.sleep(2000);
                } catch (InterruptedException interrumpido) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }
    }
}
