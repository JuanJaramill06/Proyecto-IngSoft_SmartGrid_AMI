package com.icesi.smartgrid.nucleo.dominio;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CatalogoEventosTest {

    @ParameterizedTest
    @ValueSource(strings = {"NORMAL", "VOLTAGE_SAG", "OVERLOAD", "TAMPER_ALARM", "LAST_GASP"})
    void porDefectoAceptaLosCincoCodigosDelContrato(String codigo) {
        assertTrue(CatalogoEventos.porDefecto().esValido(codigo));
    }

    @ParameterizedTest
    @ValueSource(strings = {"LAST_GASP", "TAMPER_ALARM", "OVERLOAD"})
    void porDefectoMarcaComoCriticosLastGaspTamperYOverload(String codigo) {
        assertTrue(CatalogoEventos.porDefecto().esCritico(codigo));
    }

    @ParameterizedTest
    @ValueSource(strings = {"NORMAL", "VOLTAGE_SAG"})
    void porDefectoNoMarcaComoCriticosNormalYVoltageSag(String codigo) {
        assertFalse(CatalogoEventos.porDefecto().esCritico(codigo));
    }

    @Test
    void codigoFueraDelCatalogoNoEsValidoNiCritico() {
        CatalogoEventos catalogo = CatalogoEventos.porDefecto();
        assertFalse(catalogo.esValido("CODIGO_INEXISTENTE"));
        assertFalse(catalogo.esCritico("CODIGO_INEXISTENTE"));
    }

    @Test
    void codigoNuloNoEsValidoNiCritico() {
        CatalogoEventos catalogo = CatalogoEventos.porDefecto();
        assertFalse(catalogo.esValido(null));
        assertFalse(catalogo.esCritico(null));
    }

    @Test
    void administradorPuedeQuitarUnEventoDelCatalogoActivo() {
        CatalogoEventos sinSobrecarga = CatalogoEventos.de(
                Set.of("NORMAL", "VOLTAGE_SAG", "TAMPER_ALARM", "LAST_GASP"),
                Set.of("TAMPER_ALARM", "LAST_GASP"));

        assertFalse(sinSobrecarga.esValido("OVERLOAD"));
        assertTrue(sinSobrecarga.esValido("NORMAL"));
    }

    @Test
    void unCriticoQueNoEstaEntreLosActivosEsRechazado() {
        assertThrows(IllegalArgumentException.class, () -> CatalogoEventos.de(
                Set.of("NORMAL"),
                Set.of("LAST_GASP")));
    }
}
