package com.icesi.smartgrid.distribuido.consumidor;

import com.icesi.smartgrid.distribuido.comun.FuenteDatos;
import com.icesi.smartgrid.distribuido.ingesta.EntregaIceStorm;
import com.icesi.smartgrid.nucleo.persistencia.EjecutorSql;
import com.zeroc.Ice.Communicator;
import com.zeroc.Ice.InitializationData;
import com.zeroc.Ice.ObjectAdapter;
import com.zeroc.Ice.ObjectPrx;
import com.zeroc.Ice.Properties;
import com.zeroc.Ice.Util;
import com.zeroc.IceStorm.AlreadySubscribed;
import com.zeroc.IceStorm.BadQoS;
import com.zeroc.IceStorm.InvalidSubscriber;
import com.zeroc.IceStorm.TopicManagerPrx;
import com.zeroc.IceStorm.TopicPrx;

import java.util.Map;
import java.util.TimeZone;

public final class ServidorConsumidor {

    private static final System.Logger LOG = System.getLogger(ServidorConsumidor.class.getName());

    private ServidorConsumidor() {
    }

    public static void main(String[] args) {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        InitializationData datos = new InitializationData();
        datos.properties = Util.createProperties(args);
        datos.properties.setProperty("Ice.ThreadPool.Server.Size",
                datos.properties.getPropertyWithDefault("Ice.ThreadPool.Server.Size", "4"));
        datos.properties.setProperty("Ice.ThreadPool.Server.SizeMax",
                datos.properties.getPropertyWithDefault("Ice.ThreadPool.Server.SizeMax", "4"));
        try (Communicator ice = Util.initialize(args, datos)) {
            Runtime.getRuntime().addShutdownHook(new Thread(ice::shutdown));
            BuferLecturas bufer = arrancar(ice, System.getenv());
            ice.waitForShutdown();
            bufer.close();
        }
    }

    public static BuferLecturas arrancar(Communicator ice, Map<String, String> entorno) {
        Properties p = ice.getProperties();
        int indice = p.getPropertyAsIntWithDefault("SmartGrid.Consumidor.Indice", 0);
        int total = p.getPropertyAsIntWithDefault("SmartGrid.Consumidor.Total", 1);

        EjecutorSql sql = new EjecutorSql(FuenteDatos.conPoolDelEntorno(entorno, "consumidor-" + indice));
        PersistenciaConsumidor persistencia = new PersistenciaConsumidor(sql);
        TopicManagerPrx topicos = TopicManagerPrx.checkedCast(ice.propertyToProxy("SmartGrid.TopicManager"));
        if (topicos == null) {
            throw new IllegalStateException("SmartGrid.TopicManager no apunta a un TopicManager de IceStorm");
        }
        BuferLecturas bufer = new BuferLecturas(persistencia,
                new DeadLetterPostgres(new com.icesi.smartgrid.nucleo.persistencia.RepositorioLecturaDescartada(sql)),
                p.getPropertyAsIntWithDefault("SmartGrid.Consumidor.Bufer", 10_000),
                p.getPropertyAsIntWithDefault("SmartGrid.Consumidor.Escritores", 4));

        ObjectAdapter adapter = ice.createObjectAdapter("ConsumidorAdapter");
        adapter.add(new ConsumidorCriticosIce(new ControlIdempotencia(persistencia)),
                Util.stringToIdentity(ConsumidorCriticosIce.IDENTIDAD));
        com.zeroc.Ice.Identity id = Util.stringToIdentity("consumidor-lecturas-" + indice);
        adapter.add(new ExtractorDatagrama(bufer::producir, indice, total), id);
        adapter.activate();
        ObjectPrx suscriptor = adapter.createDirectProxy(id);

        suscribir(EntregaIceStorm.topico(topicos, EntregaIceStorm.TOPICO_LECTURAS), suscriptor);
        LOG.log(System.Logger.Level.INFO, "consumidor-datagramas {0}/{1} listo", indice, total);
        return bufer;
    }

    static void suscribir(TopicPrx topico, ObjectPrx suscriptor) {
        Map<String, String> qos = Map.of("reliability", "ordered", "retryCount", "5");
        try {
            topico.subscribeAndGetPublisher(qos, suscriptor.ice_twoway());
        } catch (AlreadySubscribed yaEstaba) {
            topico.unsubscribe(suscriptor);
            try {
                topico.subscribeAndGetPublisher(qos, suscriptor.ice_twoway());
            } catch (AlreadySubscribed | InvalidSubscriber | BadQoS e) {
                throw new IllegalStateException("no se pudo rehacer la suscripcion", e);
            }
        } catch (InvalidSubscriber | BadQoS e) {
            throw new IllegalStateException("suscripcion rechazada por IceStorm", e);
        }
    }
}
