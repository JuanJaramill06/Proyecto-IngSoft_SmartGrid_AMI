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

/**
 * Proceso del consumidor-datagramas (spec 07; 2 replicas en IceGrid). Base de datos por
 * variables de entorno (RNF-02), igual que el receptor.
 *
 * <p>Dos caminos de entrada en el mismo {@code ConsumidorAdapter}:</p>
 * <ul>
 *   <li><b>Lecturas</b> (At-Most-Once): suscripcion a {@code topic.lecturas} ->
 *       {@link ExtractorDatagrama} (reparto por medidor) -> {@link BuferLecturas} ->
 *       escritores por lotes -> PostgreSQL. Lo que falla de forma repetida va a
 *       {@code lectura_descartada} ({@link DeadLetterPostgres}).</li>
 *   <li><b>Criticos</b> (Exactly-Once en efecto): {@code enviarCritico} twoway desde el
 *       emisor-confiable, identidad {@value ConsumidorCriticosIce#IDENTIDAD} en el replica-group
 *       -> {@link ControlIdempotencia} (inbox) -> PostgreSQL.</li>
 * </ul>
 *
 * <p>Propiedades: {@code SmartGrid.TopicManager}, {@code SmartGrid.Consumidor.Indice} (0..total-1),
 * {@code SmartGrid.Consumidor.Total}, {@code SmartGrid.Consumidor.Bufer} (10000) y
 * {@code SmartGrid.Consumidor.Escritores} (4, 13 §7).</p>
 */
public final class ServidorConsumidor {

    private static final System.Logger LOG = System.getLogger(ServidorConsumidor.class.getName());

    private ServidorConsumidor() {
    }

    public static void main(String[] args) {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));   // RNF-05
        InitializationData datos = new InitializationData();
        datos.properties = Util.createProperties(args);
        // Dos caminos de entrada por el mismo adapter (lecturas oneway y criticos twoway): con
        // un solo hilo, un ExtractorDatagrama bloqueado (bufer lleno) dejaria tambien esperando
        // a los criticos detras de el. Igual que el receptor, varios hilos fijos.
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
        // Proxy DIRECTO: el adapter esta en ReplicaConsumidores, y un proxy indirecto dejaria que
        // IceGrid entregue las lecturas de esta replica a la otra (que no tiene este objeto).
        ObjectPrx suscriptor = adapter.createDirectProxy(id);

        suscribir(EntregaIceStorm.topico(topicos, EntregaIceStorm.TOPICO_LECTURAS), suscriptor);
        LOG.log(System.Logger.Level.INFO, "consumidor-datagramas {0}/{1} listo", indice, total);
        return bufer;
    }

    /**
     * Suscripcion ordenada (cola por suscriptor en IceStorm, entrega en orden). Con identidad fija
     * por replica: si el proceso se reinicia, rehace la suscripcion en vez de duplicarla.
     *
     * <p>{@code retryCount}: sin el, IceStorm da de baja al suscriptor en el PRIMER fallo de
     * entrega (p. ej. un bufer lleno momentaneo), y sigue dado de baja hasta que el proceso
     * se reinicia y rehace la suscripcion; con el, reintenta antes de desuscribir.</p>
     */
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
