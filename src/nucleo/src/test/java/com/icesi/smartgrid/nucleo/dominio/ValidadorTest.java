package com.icesi.smartgrid.nucleo.dominio;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.stream.Stream;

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

    // --- AC-01-1: set de 30 casos invalidos (100% deben rechazarse), casos 1-16:
    // meter_id, transformer_id y timestamp.
    private static Stream<Arguments> casos1a8DeAC011() {
        return Stream.of(
                Arguments.of("01-meter_id muy corto", "SM-1"),
                Arguments.of("02-meter_id con letras en vez de digitos", "ABC-0001"),
                Arguments.of("03-macromedidor con solo 2 digitos", "MACRO-T-01"),
                Arguments.of("04-terminal con solo 1 digito", "TERM-1"),
                Arguments.of("05-meter_id con un digito de mas", "SM-00001"),
                Arguments.of("06-meter_id vacio", ""),
                Arguments.of("07-meter_id sin ningun prefijo del contrato", "SM-ABCD"),
                Arguments.of("08-meter_id con prefijo de macromedidor mal escrito", "MACRO-X-001")
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("casos1a8DeAC011")
    void casos1a8DeAC011MeterIdInvalido(String caso, String meterId) {
        Datagrama datagrama = new Datagrama(meterId, "T-101", AHORA, 119.6, 0.863, 4411.13,
                CatalogoEventos.NORMAL, null, null);
        List<String> errores = validador().validar(datagrama);
        assertEquals(1, errores.size(), caso);
        assertTrue(errores.get(0).contains("meter_id"), caso);
    }

    private static Stream<Arguments> casos9a13DeAC011() {
        return Stream.of(
                Arguments.of("09-transformer_id con 1 digito", "T-1"),
                Arguments.of("10-transformer_id con 2 digitos", "T-10"),
                Arguments.of("11-transformer_id con 4 digitos", "T-1000"),
                Arguments.of("12-transformer_id con prefijo invalido", "X-101"),
                Arguments.of("13-transformer_id con letras en vez de digitos", "T-ABC")
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("casos9a13DeAC011")
    void casos9a13DeAC011TransformerIdInvalido(String caso, String transformerId) {
        Datagrama datagrama = Datagrama.deContrato("SM-0001", transformerId, AHORA, 119.6, 0.863, 4411.13, CatalogoEventos.NORMAL);
        List<String> errores = validador().validar(datagrama);
        assertEquals(1, errores.size(), caso);
        assertTrue(errores.get(0).contains("transformer_id"), caso);
    }

    @Test
    void caso14DeAC011TransformerIdFueraDeLaTopologia() {
        Datagrama datagrama = Datagrama.deContrato("SM-0001", "T-999", AHORA, 119.6, 0.863, 4411.13, CatalogoEventos.NORMAL);
        List<String> errores = validador().validar(datagrama);
        assertEquals(1, errores.size());
        assertTrue(errores.get(0).contains("no existe en la topologia"));
    }

    private Validador validadorConTopologiaReal() {
        TopologiaEnMemoria topologia = new TopologiaEnMemoria(
                List.of(new Circuito("MT-01", "Norte", "Comuna 2")),
                List.of(new Transformador("T-101", "T101", "MT-01", 3.46, -76.51, "Comuna 2"),
                        new Transformador("T-102", "T102", "MT-01", 3.46, -76.51, "Comuna 2")),
                List.of(new Medidor("MACRO-T-101", "T-101", true), new Medidor("SM-0001", "T-101", false)));
        return new Validador(topologia, CatalogoEventos.porDefecto(), () -> AHORA);
    }

    @Test
    void unMedidorInventadoSeRechaza() {
        Datagrama datagrama = Datagrama.deContrato("SM-9999", "T-101", AHORA, 119.6, 0.863, 4411.13, CatalogoEventos.NORMAL);
        List<String> errores = validadorConTopologiaReal().validar(datagrama);
        assertEquals(1, errores.size());
        assertTrue(errores.get(0).contains("no existe o no pertenece"));
    }

    @Test
    void unMedidorRealPeroDeOtroTransformadorSeRechaza() {
        // SM-0001 es real, pero de T-101, no de T-102.
        Datagrama datagrama = Datagrama.deContrato("SM-0001", "T-102", AHORA, 119.6, 0.863, 4411.13, CatalogoEventos.NORMAL);
        List<String> errores = validadorConTopologiaReal().validar(datagrama);
        assertEquals(1, errores.size());
        assertTrue(errores.get(0).contains("no existe o no pertenece"));
    }

    @Test
    void unTerminalDeCampoNoNecesitaMedidorRegistrado() {
        // TERM-xxx no tiene fila en medidor (no es un medidor fijo): no aplica esta regla.
        Datagrama datagrama = Datagrama.deContrato("TERM-001", "T-101", AHORA, 119.6, 0.863, 4411.13, CatalogoEventos.NORMAL);
        assertEquals(List.of(), validadorConTopologiaReal().validar(datagrama));
    }

    @Test
    void caso15DeAC011TimestampNulo() {
        Datagrama datagrama = new Datagrama("SM-0001", "T-101", null, 119.6, 0.863, 4411.13, CatalogoEventos.NORMAL, null, null);
        List<String> errores = validador().validar(datagrama);
        assertEquals(1, errores.size());
        assertTrue(errores.get(0).contains("timestamp"));
    }

    @Test
    void caso16DeAC011TimestampMasDeCincoMinutosEnElFuturo() {
        Datagrama datagrama = Datagrama.deContrato("SM-0001", "T-101", AHORA.plus(6, ChronoUnit.MINUTES),
                119.6, 0.863, 4411.13, CatalogoEventos.NORMAL);
        List<String> errores = validador().validar(datagrama);
        assertEquals(1, errores.size());
        assertTrue(errores.get(0).contains("futuro"));
    }

    // --- AC-01-1, casos 17-30: voltage_rms, active_power, cumulative_kwh y event_code.
    private static Stream<Arguments> casos17a20DeAC011() {
        return Stream.of(
                Arguments.of("17-voltage_rms levemente negativo", -0.1),
                Arguments.of("18-voltage_rms muy negativo", -50.0),
                Arguments.of("19-voltage_rms levemente sobre el limite", 400.1),
                Arguments.of("20-voltage_rms muy por encima del limite", 1000.0)
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("casos17a20DeAC011")
    void casos17a20DeAC011VoltageRmsFueraDeRango(String caso, double voltaje) {
        Datagrama datagrama = Datagrama.deContrato("SM-0001", "T-101", AHORA, voltaje, 0.863, 4411.13, CatalogoEventos.NORMAL);
        List<String> errores = validador().validar(datagrama);
        assertEquals(1, errores.size(), caso);
        assertTrue(errores.get(0).contains("voltage_rms"), caso);
    }

    private static Stream<Arguments> casos21a22DeAC011() {
        return Stream.of(
                Arguments.of("21-active_power levemente negativo", -0.1),
                Arguments.of("22-active_power muy negativo", -100.0)
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("casos21a22DeAC011")
    void casos21a22DeAC011ActivePowerNegativo(String caso, double activePower) {
        Datagrama datagrama = Datagrama.deContrato("SM-0001", "T-101", AHORA, 119.6, activePower, 4411.13, CatalogoEventos.NORMAL);
        List<String> errores = validador().validar(datagrama);
        assertEquals(1, errores.size(), caso);
        assertTrue(errores.get(0).contains("active_power"), caso);
    }

    private static Stream<Arguments> casos23a24DeAC011() {
        return Stream.of(
                Arguments.of("23-cumulative_kwh levemente negativo", -0.1),
                Arguments.of("24-cumulative_kwh muy negativo", -100.0)
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("casos23a24DeAC011")
    void casos23a24DeAC011CumulativeKwhNegativo(String caso, double cumulativeKwh) {
        Datagrama datagrama = Datagrama.deContrato("SM-0001", "T-101", AHORA, 119.6, 0.863, cumulativeKwh, CatalogoEventos.NORMAL);
        List<String> errores = validador().validar(datagrama);
        assertEquals(1, errores.size(), caso);
        assertTrue(errores.get(0).contains("cumulative_kwh"), caso);
    }

    private static Stream<Arguments> casos25a30DeAC011() {
        return Stream.of(
                Arguments.of("25-event_code fuera del catalogo", "CODIGO_INEXISTENTE"),
                Arguments.of("26-event_code vacio", ""),
                Arguments.of("27-event_code en minuscula no coincide con el catalogo", "normal"),
                Arguments.of("28-event_code con espacio final no coincide con el catalogo", "NORMAL ")
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("casos25a30DeAC011")
    void casos25a28DeAC011EventCodeFueraDelCatalogo(String caso, String eventCode) {
        Datagrama datagrama = Datagrama.deContrato("SM-0001", "T-101", AHORA, 119.6, 0.863, 4411.13, eventCode);
        List<String> errores = validador().validar(datagrama);
        assertEquals(1, errores.size(), caso);
        assertTrue(errores.get(0).contains("event_code"), caso);
    }

    @Test
    void caso29DeAC011OverloadEnUnSmartMeterSeRechaza() {
        Datagrama datagrama = Datagrama.deContrato("SM-0001", "T-101", AHORA, 119.6, 0.863, 4411.13, CatalogoEventos.OVERLOAD);
        List<String> errores = validador().validar(datagrama);
        assertEquals(1, errores.size());
        assertTrue(errores.get(0).contains("OVERLOAD"));
    }

    @Test
    void caso30DeAC011OverloadEnUnaTerminalDeCampoSeRechaza() {
        Datagrama datagrama = Datagrama.deContrato("TERM-001", "T-101", AHORA, 119.6, 0.863, 4411.13, CatalogoEventos.OVERLOAD);
        List<String> errores = validador().validar(datagrama);
        assertEquals(1, errores.size());
        assertTrue(errores.get(0).contains("OVERLOAD"));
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

    /**
     * AC-01-3: un evento critico se identifica como tal en <= 1 ms de CPU de dominio.
     * Se mide tiempo de pared (no hay I/O ni concurrencia en esCritico, asi que es una cota
     * razonable); se calienta la JVM antes de medir para que el JIT ya haya compilado el metodo.
     */
    @Test
    void esCriticoClasificaUnEventoCriticoEnMenosDeUnMilisegundo() {
        Validador validador = validador();
        Datagrama critico = Datagrama.deContrato("MACRO-T-001", "T-101", AHORA, 119.6, 0.863, 4411.13, CatalogoEventos.LAST_GASP);

        for (int i = 0; i < 10_000; i++) {
            validador.esCritico(critico);
        }

        long inicioNs = System.nanoTime();
        boolean esCritico = validador.esCritico(critico);
        long duracionNs = System.nanoTime() - inicioNs;

        assertTrue(esCritico);
        assertTrue(duracionNs <= 1_000_000, "esCritico tardo " + duracionNs + " ns (limite 1 ms, AC-01-3)");
    }

    /**
     * Caso limite: la topologia aun no se cargo (arranque del sistema, antes de
     * "Cargar listado red"). Ningun transformer_id existe todavia, asi que todo datagrama,
     * aunque tenga formato valido, se rechaza por topologia vacia y no se bloquea el sistema.
     */
    @Test
    void conTopologiaVaciaNingunTransformerIdExisteAunConFormatoValido() {
        Topologia topologiaVacia = transformerId -> false;
        Validador validadorSinTopologia = new Validador(topologiaVacia, CatalogoEventos.porDefecto(), () -> AHORA);

        Datagrama datagrama = Datagrama.deContrato("SM-0001", "T-101", AHORA, 119.6, 0.863, 4411.13, CatalogoEventos.NORMAL);
        List<String> errores = validadorSinTopologia.validar(datagrama);

        assertEquals(1, errores.size());
        assertTrue(errores.get(0).contains("no existe en la topologia"));
    }
}
