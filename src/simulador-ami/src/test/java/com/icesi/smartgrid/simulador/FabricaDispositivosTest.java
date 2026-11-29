package com.icesi.smartgrid.simulador;

import com.icesi.smartgrid.nucleo.dominio.TipoDispositivo;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FabricaDispositivosTest {

    private ParametrosSimulacion parametros(int medidores, int macros, int terminales) {
        return new ParametrosSimulacion(ParametrosSimulacion.Modo.CONTINUO, 24, 60, 0,
                medidores, macros, terminales, "http://localhost:8081", 1L, null, 0, "r1");
    }

    @Test
    void creaElNumeroDeDispositivosPedido() {
        List<GeneradorDispositivo> dispositivos = FabricaDispositivos.crear(parametros(10, 2, 3));
        assertEquals(15, dispositivos.size());
    }

    @Test
    void todosLosIdsRespetanElContrato() {
        List<GeneradorDispositivo> dispositivos = FabricaDispositivos.crear(parametros(10, 2, 3));
        for (GeneradorDispositivo d : dispositivos) {
            assertTrue(TipoDispositivo.deducir(d.meterId()) != null,
                    "meter_id invalido: " + d.meterId());
        }
    }

    @Test
    void macrosYMedidoresQuedanEnTransformadoresExistentes() {
        List<GeneradorDispositivo> dispositivos = FabricaDispositivos.crear(parametros(10, 2, 0));
        Set<String> transformadoresDeMacros = dispositivos.stream()
                .filter(d -> TipoDispositivo.deducir(d.meterId()) == TipoDispositivo.MACROMEDIDOR)
                .map(GeneradorDispositivo::transformerId)
                .collect(Collectors.toSet());
        assertEquals(2, transformadoresDeMacros.size());

        for (GeneradorDispositivo d : dispositivos) {
            if (TipoDispositivo.deducir(d.meterId()) == TipoDispositivo.SMART_METER) {
                assertTrue(transformadoresDeMacros.contains(d.transformerId()));
            }
        }
    }

    @Test
    void usaLosIdsRealesDelPilotoComoElDataset() {
        // medidores.csv: SM-0001..SM-0008 en T-101, SM-0009 en T-102; 20 transformadores por circuito.
        List<GeneradorDispositivo> d = FabricaDispositivos.crear(parametros(640, 80, 0));
        assertEquals("MACRO-T-101", d.get(0).meterId());
        assertEquals("T-120", d.get(19).transformerId());
        assertEquals("T-201", d.get(20).transformerId());
        assertEquals("MACRO-T-420", d.get(79).meterId());
        GeneradorDispositivo sm9 = d.get(80 + 8);
        assertEquals("SM-0009", sm9.meterId());
        assertEquals("T-102", sm9.transformerId());
        assertEquals("T-420", d.get(80 + 639).transformerId());
        // Mas alla de 80 transformadores vuelve a empezar: nunca un transformador inexistente.
        assertEquals("T-101", FabricaDispositivos.idTransformador(80));
    }

    @Test
    void esDeterministaConLaMismaSemilla() {
        List<GeneradorDispositivo> a = FabricaDispositivos.crear(parametros(5, 1, 1));
        List<GeneradorDispositivo> b = FabricaDispositivos.crear(parametros(5, 1, 1));
        assertEquals(
                a.stream().map(GeneradorDispositivo::meterId).toList(),
                b.stream().map(GeneradorDispositivo::meterId).toList());
    }
}
