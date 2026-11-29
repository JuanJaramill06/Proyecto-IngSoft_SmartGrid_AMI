package com.icesi.smartgrid.simulador;

import com.icesi.smartgrid.nucleo.dominio.CatalogoEventos;
import com.icesi.smartgrid.nucleo.dominio.Datagrama;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InyectorCriticosTest {

    private Datagrama normal(String meterId, String transformerId) {
        return Datagrama.deContrato(meterId, transformerId, Instant.now(), 120, 1, 100,
                CatalogoEventos.NORMAL);
    }

    @Test
    void conSemillasConsecutivasElPrimerMensajeDeCadaDispositivoTambienPuedeSerCritico() {
        // Como en una corrida corta: 720 dispositivos (semilla+1000+indice), un mensaje cada uno,
        // 2 % de criticos. Antes salian 0 (primer nextDouble casi igual con semillas vecinas).
        int criticos = 0;
        for (int indice = 0; indice < 720; indice++) {
            InyectorCriticos inyector = new InyectorCriticos(0.02, 42 + 1000 + indice);
            if (!CatalogoEventos.NORMAL.equals(inyector.aplicar(normal("SM-0001", "T-101")).eventCode())) {
                criticos++;
            }
        }
        assertTrue(criticos >= 4 && criticos <= 30, "esperados ~14 criticos, salieron " + criticos);
    }

    @Test
    void pctCeroNuncaInyecta() {
        InyectorCriticos inyector = new InyectorCriticos(0, 1L);
        for (int i = 0; i < 100; i++) {
            assertEquals(CatalogoEventos.NORMAL, inyector.aplicar(normal("SM-0001", "T-101")).eventCode());
        }
    }

    @Test
    void pctUnoSiempreInyecta() {
        InyectorCriticos inyector = new InyectorCriticos(1, 1L);
        for (int i = 0; i < 100; i++) {
            assertTrue(!CatalogoEventos.NORMAL.equals(inyector.aplicar(normal("SM-0001", "T-101")).eventCode()));
        }
    }

    @Test
    void soloInyectaLastGaspOTamperEnMedidores() {
        InyectorCriticos inyector = new InyectorCriticos(1, 2L);
        Set<String> codigosVistos = new HashSet<>();
        for (int i = 0; i < 200; i++) {
            codigosVistos.add(inyector.aplicar(normal("SM-0001", "T-101")).eventCode());
        }
        assertTrue(Set.of(CatalogoEventos.LAST_GASP, CatalogoEventos.TAMPER_ALARM).containsAll(codigosVistos));
    }

    @Test
    void puedeInyectarOverloadSoloEnMacromedidores() {
        InyectorCriticos inyector = new InyectorCriticos(1, 3L);
        Set<String> codigosVistos = new HashSet<>();
        for (int i = 0; i < 200; i++) {
            codigosVistos.add(inyector.aplicar(normal("MACRO-T-101", "T-101")).eventCode());
        }
        assertTrue(codigosVistos.contains(CatalogoEventos.OVERLOAD));
    }

    @Test
    void mismaSemillaMismaDecision() {
        InyectorCriticos a = new InyectorCriticos(0.5, 7L);
        InyectorCriticos b = new InyectorCriticos(0.5, 7L);
        for (int i = 0; i < 50; i++) {
            assertEquals(a.aplicar(normal("SM-0001", "T-101")).eventCode(),
                    b.aplicar(normal("SM-0001", "T-101")).eventCode());
        }
    }

    @Test
    void rechazaPctFueraDeRango() {
        assertThrows(IllegalArgumentException.class, () -> new InyectorCriticos(-0.1, 1L));
        assertThrows(IllegalArgumentException.class, () -> new InyectorCriticos(1.1, 1L));
    }
}
