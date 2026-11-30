package com.icesi.smartgrid.distribuido.maestro;

import com.icesi.smartgrid.distribuido.comun.FuenteDatos;
import com.icesi.smartgrid.nucleo.persistencia.EjecutorSql;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioBalance;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioLecturas;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioTopologia;
import com.zeroc.Ice.Communicator;
import com.zeroc.Ice.InitializationData;
import com.zeroc.Ice.ObjectAdapter;
import com.zeroc.Ice.Properties;
import com.zeroc.Ice.Util;

import java.util.Map;
import java.util.TimeZone;

public final class ServidorMaestro {

    private static final System.Logger LOG = System.getLogger(ServidorMaestro.class.getName());

    private ServidorMaestro() {
    }

    public static void main(String[] args) {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        InitializationData datos = new InitializationData();
        datos.properties = Util.createProperties(args);

        try (Communicator ice = Util.initialize(args, datos)) {
            Runtime.getRuntime().addShutdownHook(new Thread(ice::shutdown));
            arrancar(ice, System.getenv());
            ice.waitForShutdown();
        }
    }

    public static ServicioAnaliticaIce arrancar(Communicator ice, Map<String, String> entorno) {
        Properties propiedades = ice.getProperties();
        EjecutorSql sql = new EjecutorSql(FuenteDatos.conPoolDelEntorno(entorno, "maestro"));
        ServicioAnaliticaIce servant = new ServicioAnaliticaIce(new RepositorioLecturas(sql),
                new RepositorioTopologia(sql), new RepositorioBalance(sql),
                propiedades.getPropertyAsIntWithDefault("SmartGrid.Balance.PlazoReasignacionMs", 2000));

        ObjectAdapter adapter = ice.createObjectAdapter("MaestroAdapter");
        adapter.add(servant, Util.stringToIdentity(ServicioAnaliticaIce.IDENTIDAD));
        adapter.activate();
        LOG.log(System.Logger.Level.INFO, "maestro-analitica listo");
        return servant;
    }
}
