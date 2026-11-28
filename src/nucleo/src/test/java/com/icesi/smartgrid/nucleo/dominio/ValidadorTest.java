package com.icesi.smartgrid.nucleo.dominio;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ValidadorTest {

    private static final Instant AHORA = Instant.parse("2025-01-01T00:00:00Z");
    private static final Topologia TOPOLOGIA_T101 = id -> id.equals("T-101");

    private Validador validador() {
        return new Validador(TOPOLOGIA_T101, CatalogoEventos.porDefecto(), () -> AHORA);
    }

    private Datagrama datagramaValido() {
        return Datagrama.deContrato("SM-0001", "T-101", AHORA, 119.6, 0.863, 4411.13, CatalogoEventos.NORMAL);
    }

    @Test
    void datagramaValidoNoTieneErrores() {
        assertTrue(validador().validar(datagramaValido()).isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"SM-1", "ABC-0001", "MACRO-T-01", "TERM-1", "SM-00001", ""})
    void meterIdConFormatoInvalidoSeRechaza(String meterId) {
        Datagrama datagrama = new Datagrama(meterId, "T-101", AHORA, 119.6, 0.863, 4411.13, CatalogoEventos.NORMAL, null, null);
        List<String> errores = validador().validar(datagrama);
        assertEquals(1, errores.size());
        assertTrue(errores.get(0).contains("meter_id"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"T-1", "T-10", "T-1000", "X-101", "T-ABC"})
    void transformerIdConFormatoInvalidoSeRechaza(String transformerId) {
        Datagrama datagrama = Datagrama.deContrato("SM-0001", transformerId, AHORA, 119.6, 0.863, 4411.13, CatalogoEventos.NORMAL);
        List<String> errores = validador().validar(datagrama);
        assertEquals(1, errores.size());
        assertTrue(errores.get(0).contains("transformer_id"));
    }

    @Test
    void transformerIdConFormatoValidoPeroFueraDeLaTopologiaSeRechaza() {
        Datagrama datagrama = Datagrama.deContrato("SM-0001", "T-999", AHORA, 119.6, 0.863, 4411.13, CatalogoEventos.NORMAL);
        List<String> errores = validador().validar(datagrama);
        assertEquals(1, errores.size());
        assertTrue(errores.get(0).contains("no existe en la topologia"));
    }

    @Test
    void timestampNuloSeRechaza() {
        Datagrama datagrama = new Datagrama("SM-0001", "T-101", null, 119.6, 0.863, 4411.13, CatalogoEventos.NORMAL, null, null);
        List<String> errores = validador().validar(datagrama);
        assertEquals(1, errores.size());
        assertTrue(errores.get(0).contains("timestamp"));
    }

    @Test
    void timestampMasDeCincoMinutosEnElFuturoSeRechaza() {
        Datagrama datagrama = Datagrama.deContrato("SM-0001", "T-101", AHORA.plus(6, ChronoUnit.MINUTES),
                119.6, 0.863, 4411.13, CatalogoEventos.NORMAL);
        List<String> errores = validador().validar(datagrama);
        assertEquals(1, errores.size());
        assertTrue(errores.get(0).contains("futuro"));
    }

    @Test
    void timestampHastaCincoMinutosEnElFuturoSeAcepta() {
        Datagrama datagrama = Datagrama.deContrato("SM-0001", "T-101", AHORA.plus(5, ChronoUnit.MINUTES),
                119.6, 0.863, 4411.13, CatalogoEventos.NORMAL);
        assertTrue(validador().validar(datagrama).isEmpty());
    }

    @Test
    void variosCamposInvalidosAcumulanVariosErrores() {
        Datagrama datagrama = new Datagrama("SM-1", "T-1", null, 119.6, 0.863, 4411.13, CatalogoEventos.NORMAL, null, null);
        List<String> errores = validador().validar(datagrama);
        assertEquals(3, errores.size());
        assertTrue(errores.stream().anyMatch(e -> e.contains("meter_id")));
        assertTrue(errores.stream().anyMatch(e -> e.contains("transformer_id")));
        assertTrue(errores.stream().anyMatch(e -> e.contains("timestamp")));
    }

    @ParameterizedTest
    @ValueSource(doubles = {-0.1, 400.1, 500})
    void voltageRmsFueraDeRangoSeRechaza(double voltaje) {
        Datagrama datagrama = Datagrama.deContrato("SM-0001", "T-101", AHORA, voltaje, 0.863, 4411.13, CatalogoEventos.NORMAL);
        List<String> errores = validador().validar(datagrama);
        assertEquals(1, errores.size());
        assertTrue(errores.get(0).contains("voltage_rms"));
    }

    @ParameterizedTest
    @ValueSource(doubles = {0, 400})
    void voltageRmsEnLosLimitesSeAcepta(double voltaje) {
        Datagrama datagrama = Datagrama.deContrato("SM-0001", "T-101", AHORA, voltaje, 0.863, 4411.13, CatalogoEventos.NORMAL);
        assertTrue(validador().validar(datagrama).isEmpty());
    }

    @Test
    void activePowerNegativoSeRechaza() {
        Datagrama datagrama = Datagrama.deContrato("SM-0001", "T-101", AHORA, 119.6, -0.1, 4411.13, CatalogoEventos.NORMAL);
        List<String> errores = validador().validar(datagrama);
        assertEquals(1, errores.size());
        assertTrue(errores.get(0).contains("active_power"));
    }

    @Test
    void cumulativeKwhNegativoSeRechaza() {
        Datagrama datagrama = Datagrama.deContrato("SM-0001", "T-101", AHORA, 119.6, 0.863, -1, CatalogoEventos.NORMAL);
        List<String> errores = validador().validar(datagrama);
        assertEquals(1, errores.size());
        assertTrue(errores.get(0).contains("cumulative_kwh"));
    }

    @Test
    void cumulativeKwhDecrecienteNoSeRechaza() {
        Datagrama datagrama = Datagrama.deContrato("SM-0001", "T-101", AHORA, 119.6, 0.863, 10.0, CatalogoEventos.NORMAL);
        assertTrue(validador().validar(datagrama).isEmpty());
    }

    @Test
    void eventCodeFueraDelCatalogoSeRechaza() {
        Datagrama datagrama = Datagrama.deContrato("SM-0001", "T-101", AHORA, 119.6, 0.863, 4411.13, "CODIGO_INEXISTENTE");
        List<String> errores = validador().validar(datagrama);
        assertEquals(1, errores.size());
        assertTrue(errores.get(0).contains("event_code"));
    }

    @Test
    void overloadEnUnSmartMeterSeRechaza() {
        Datagrama datagrama = Datagrama.deContrato("SM-0001", "T-101", AHORA, 119.6, 0.863, 4411.13, CatalogoEventos.OVERLOAD);
        List<String> errores = validador().validar(datagrama);
        assertEquals(1, errores.size());
        assertTrue(errores.get(0).contains("OVERLOAD"));
    }

    @Test
    void overloadEnUnMacromedidorSeAcepta() {
        Datagrama datagrama = Datagrama.deContrato("MACRO-T-001", "T-101", AHORA, 119.6, 0.863, 4411.13, CatalogoEventos.OVERLOAD);
        assertTrue(validador().validar(datagrama).isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"LAST_GASP", "TAMPER_ALARM", "OVERLOAD"})
    void esCriticoClasificaLosEventosCriticos(String eventCode) {
        Datagrama datagrama = Datagrama.deContrato("MACRO-T-001", "T-101", AHORA, 119.6, 0.863, 4411.13, eventCode);
        assertTrue(validador().esCritico(datagrama));
    }

    @ParameterizedTest
    @ValueSource(strings = {"NORMAL", "VOLTAGE_SAG"})
    void esCriticoNoClasificaLosEventosNoCriticos(String eventCode) {
        Datagrama datagrama = Datagrama.deContrato("SM-0001", "T-101", AHORA, 119.6, 0.863, 4411.13, eventCode);
        assertTrue(!validador().esCritico(datagrama));
    }
}
