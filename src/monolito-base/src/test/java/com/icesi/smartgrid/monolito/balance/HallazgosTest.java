package com.icesi.smartgrid.monolito.balance;

import com.icesi.smartgrid.nucleo.analitica.CalculadorBalance;
import com.icesi.smartgrid.nucleo.dominio.ClaseRiesgo;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioBalance.Hallazgo;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioBalance.TipoHallazgo;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** D-13 (racha >= 3 meses consecutivos en ALTO_RIESGO), coherente con CalculadorBalance. */
class HallazgosTest {

    /** Perdida % por mes a partir de un texto: "1:3 2:15 3:12" (mes:perdida). */
    private static Map<String, Map<Integer, Double>> serie(String entidad, String texto) {
        Map<Integer, Double> porMes = new TreeMap<>();
        for (String par : texto.trim().split("\\s+")) {
            String[] mp = par.split(":");
            porMes.put(Integer.parseInt(mp[0]), Double.parseDouble(mp[1]));
        }
        return Map.of(entidad, porMes);
    }

    private static List<Hallazgo> hallazgos(String texto) {
        return ServicioBalance.hallazgosDe(TipoHallazgo.TRANSFORMADOR, serie("T-101", texto));
    }

    @Test
    void tresMesesSeguidosEsHallazgoConSuRangoYMedia() {
        assertEquals(List.of(new Hallazgo(TipoHallazgo.TRANSFORMADOR, "T-101", 2, 4, 14.0)),
                hallazgos("1:3 2:15 3:12 4:15 5:2"));
    }

    @Test
    void dosMesesNoAlcanzan() {
        assertEquals(List.of(), hallazgos("1:15 2:15 3:3 4:15 5:15"));
    }

    @Test
    void unMesFaltanteCortaLaRacha() {
        // Sin datos de marzo no hay tres meses CONSECUTIVOS.
        assertEquals(List.of(), hallazgos("1:15 2:15 4:15 5:15"));
    }

    @Test
    void dosRachasDanDosHallazgos() {
        assertEquals(List.of(
                        new Hallazgo(TipoHallazgo.TRANSFORMADOR, "T-101", 1, 3, 11.0),
                        new Hallazgo(TipoHallazgo.TRANSFORMADOR, "T-101", 6, 12, 20.0)),
                hallazgos("1:11 2:11 3:11 4:5 5:5 6:20 7:20 8:20 9:20 10:20 11:20 12:20"));
    }

    @Test
    void elUmbralEsMayorQueDiezPorCiento() {
        assertEquals(List.of(), hallazgos("1:10 2:10 3:10"), "10 % exacto es NORMAL (D-08)");
    }

    @Test
    void coincideConEsCriticoContinuoDeNucleo() {
        CalculadorBalance calculador = new CalculadorBalance();
        String[] casos = {"1:3 2:15 3:12 4:15 5:2", "1:15 2:15 3:3 4:15 5:15", "1:11 2:11 3:11", "1:9 2:20 3:20"};
        for (String caso : casos) {
            List<ClaseRiesgo> clases = serie("x", caso).get("x").values().stream().map(ClaseRiesgo::clasificar).toList();
            assertEquals(calculador.esCriticoContinuo(clases), !hallazgos(caso).isEmpty(), caso);
        }
    }
}
